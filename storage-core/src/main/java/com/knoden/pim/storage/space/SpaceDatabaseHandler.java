package com.knoden.pim.storage.space;

import com.knoden.pim.events.SpacePolicy;
import com.knoden.pim.profile.Profile;
import com.knoden.pim.profile.ProfileRoster;
import com.knoden.pim.profile.TenantScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies space changes, each in one transaction, checking every rule against the tables as they
 * are inside it: the space row is locked first ({@link SpaceRepository#lockById}), so two changes
 * to one space run one after the other and never both pass a "last manager" check. Every method
 * returns null when applied, otherwise a short reason to show the person. {@code actor} is always
 * the current profile, never a payload value - see {@code SpaceMessage}.
 * <p>
 * A space someone isn't on gets the same answer as one that doesn't exist ({@link #NOT_ON}), so
 * nobody learns that a matter exists by trying its id. Only someone the edition lets set screens
 * is told more, since screening doesn't need membership.
 * <p>
 * Deleting is three steps, because a space's data must be purged from inside its tenant scope,
 * which can't be entered mid-transaction: {@link #sealForDeletion} (nobody enters it from then on),
 * then {@link SpaceDataPurger}, then {@link #deleteSealed}. A crash between them leaves a sealed
 * space - unreachable, and deleting again finishes the job.
 */
@Component
@Transactional
public class SpaceDatabaseHandler {

    static final String NOT_ON = "you're not on that space";
    static final int NAME_MAX = 200;
    static final int REASON_MAX = 500;

    private final SpaceRepository spaces;
    private final SpaceMemberRepository members;
    private final SpaceScreenRepository screens;
    private final ObjectProvider<SpacePolicy> policy;
    private final ObjectProvider<ProfileRoster> roster;

    public SpaceDatabaseHandler(SpaceRepository spaces, SpaceMemberRepository members, SpaceScreenRepository screens,
                                ObjectProvider<SpacePolicy> policy, ObjectProvider<ProfileRoster> roster) {
        this.spaces = spaces;
        this.members = members;
        this.screens = screens;
        this.policy = policy;
        this.roster = roster;
    }

    public String open(String actor, UUID spaceId, String name) {
        if (!policy().mayOpen(actor)) {
            return "you can't open spaces here";
        }
        String clean = cleanName(name);
        if (clean == null) {
            return "a space needs a name of 1 to " + NAME_MAX + " characters";
        }
        if (spaces.existsById(spaceId)) {
            return "that space already exists";
        }
        spaces.save(new SpaceRecord(spaceId, clean, actor));
        members.save(new SpaceMemberRecord(spaceId, actor, true, actor));
        return null;
    }

    /** Adds someone, or changes whether they manage it if they're on it already. */
    public String addMember(String actor, UUID spaceId, String profileId, boolean manager) {
        Optional<SpaceRecord> space = managedLive(actor, spaceId);
        if (space.isEmpty()) {
            return managerRefusal(actor, spaceId);
        }
        if (!isKnownPerson(profileId)) {
            return "there's nobody here by that name";
        }
        if (screens.existsBySpaceIdAndProfileId(spaceId, profileId)) {
            return "they're screened from this space";
        }
        Optional<SpaceMemberRecord> existing = members.findBySpaceIdAndProfileId(spaceId, profileId);
        if (existing.isPresent()) {
            SpaceMemberRecord member = existing.get();
            if (member.isManager() == manager) {
                return manager ? "they already manage it" : "they're already on it";
            }
            if (!manager && members.countBySpaceIdAndManagerTrue(spaceId) == 1) {
                return "it needs at least one manager - make someone else a manager first";
            }
            member.setManager(manager);
            return null;
        }
        members.save(new SpaceMemberRecord(spaceId, profileId, manager, actor));
        return null;
    }

    public String removeMember(String actor, UUID spaceId, String profileId) {
        if (actor.equals(profileId)) {
            return leave(actor, spaceId);
        }
        if (managedLive(actor, spaceId).isEmpty()) {
            return managerRefusal(actor, spaceId);
        }
        Optional<SpaceMemberRecord> member = members.findBySpaceIdAndProfileId(spaceId, profileId);
        if (member.isEmpty()) {
            return "they're not on it";
        }
        if (member.get().isManager() && members.countBySpaceIdAndManagerTrue(spaceId) == 1) {
            return "it needs at least one manager - make someone else a manager first";
        }
        members.delete(member.get());
        return null;
    }

    public String leave(String actor, UUID spaceId) {
        Optional<SpaceRecord> space = spaces.lockById(spaceId).filter(s -> s.getDeletingSince() == null);
        Optional<SpaceMemberRecord> member = members.findBySpaceIdAndProfileId(spaceId, actor);
        if (space.isEmpty() || member.isEmpty()) {
            return NOT_ON;
        }
        if (member.get().isManager() && members.countBySpaceIdAndManagerTrue(spaceId) == 1) {
            return "you're its last manager - make someone else a manager first, or close it";
        }
        members.delete(member.get());
        return null;
    }

    /** Screens {@code profileId}, taking them off the space in the same transaction. */
    public String screen(String actor, UUID spaceId, String profileId, String reason) {
        if (!policy().mayScreen(actor)) {
            return "you can't set screens here";
        }
        if (spaces.lockById(spaceId).filter(s -> s.getDeletingSince() == null).isEmpty()) {
            return "there's no such space";
        }
        if (!isKnownPerson(profileId)) {
            return "there's nobody here by that name";
        }
        if (screens.existsBySpaceIdAndProfileId(spaceId, profileId)) {
            return "they're screened from it already";
        }
        String cleanReason = reason == null ? null : reason.replaceAll("\\p{Cntrl}", " ").strip();
        if (cleanReason != null && cleanReason.length() > REASON_MAX) {
            return "the reason can be at most " + REASON_MAX + " characters";
        }
        Optional<SpaceMemberRecord> member = members.findBySpaceIdAndProfileId(spaceId, profileId);
        if (member.isPresent()) {
            if (member.get().isManager() && members.countBySpaceIdAndManagerTrue(spaceId) == 1) {
                return "they're its last manager - make someone else a manager first";
            }
            members.delete(member.get());
        }
        screens.save(new SpaceScreenRecord(spaceId, profileId,
                cleanReason == null || cleanReason.isEmpty() ? null : cleanReason, actor));
        return null;
    }

    /** Lifts a screen; it doesn't put them back on the space. */
    public String liftScreen(String actor, UUID spaceId, String profileId) {
        if (!policy().mayScreen(actor)) {
            return "you can't set screens here";
        }
        if (spaces.lockById(spaceId).isEmpty()) {
            return "there's no such space";
        }
        Optional<SpaceScreenRecord> screen = screens.findBySpaceIdAndProfileId(spaceId, profileId);
        if (screen.isEmpty()) {
            return "they aren't screened from it";
        }
        screens.delete(screen.get());
        return null;
    }

    public String close(String actor, UUID spaceId) {
        Optional<SpaceRecord> space = managedLive(actor, spaceId);
        if (space.isEmpty()) {
            return managerRefusal(actor, spaceId);
        }
        if (space.get().getClosedAt() != null) {
            return "it's closed already";
        }
        space.get().setClosedAt(LocalDateTime.now());
        return null;
    }

    public String reopen(String actor, UUID spaceId) {
        Optional<SpaceRecord> space = managedLive(actor, spaceId);
        if (space.isEmpty()) {
            return managerRefusal(actor, spaceId);
        }
        if (space.get().getClosedAt() == null) {
            return "it's open already";
        }
        space.get().setClosedAt(null);
        return null;
    }

    /** First step of deleting: from now on nobody enters the space except to purge it. Repeating it on
     * a space already sealed is allowed, so an interrupted delete can be finished. */
    public String sealForDeletion(String actor, UUID spaceId) {
        Optional<SpaceRecord> space = spaces.lockById(spaceId);
        boolean manager = members.findBySpaceIdAndProfileId(spaceId, actor).map(SpaceMemberRecord::isManager).orElse(false);
        if (space.isEmpty() || !manager) {
            return space.isPresent() && members.existsBySpaceIdAndProfileId(spaceId, actor)
                    ? "only a manager can do that" : NOT_ON;
        }
        if (space.get().getDeletingSince() == null) {
            space.get().setDeletingSince(LocalDateTime.now());
        }
        return null;
    }

    /** Last step of deleting, after {@link SpaceDataPurger}: the membership, the screens and the space itself. */
    public String deleteSealed(String actor, UUID spaceId) {
        Optional<SpaceRecord> space = spaces.lockById(spaceId);
        boolean manager = members.findBySpaceIdAndProfileId(spaceId, actor).map(SpaceMemberRecord::isManager).orElse(false);
        if (space.isEmpty() || !manager || space.get().getDeletingSince() == null) {
            return NOT_ON;
        }
        members.deleteBySpaceId(spaceId);
        screens.deleteBySpaceId(spaceId);
        spaces.delete(space.get());
        return null;
    }

    /**
     * Takes a person whose account is being erased off every space. What they did in a space stays
     * with it, as when anyone leaves; their screens stay too, so an account given the same id later is
     * still kept out. A space left with no manager this way keeps its data until the edition decides.
     */
    public void forget(String profileId) {
        members.deleteByProfileId(profileId);
    }

    // ── Rules shared by the changes ─────────────────────────────────────────

    /** The space, locked, when {@code actor} manages it and it isn't being deleted. */
    private Optional<SpaceRecord> managedLive(String actor, UUID spaceId) {
        Optional<SpaceRecord> space = spaces.lockById(spaceId).filter(s -> s.getDeletingSince() == null);
        boolean manager = members.findBySpaceIdAndProfileId(spaceId, actor).map(SpaceMemberRecord::isManager).orElse(false);
        return manager ? space : Optional.empty();
    }

    private String managerRefusal(String actor, UUID spaceId) {
        boolean on = members.existsBySpaceIdAndProfileId(spaceId, actor)
                && spaces.findById(spaceId).map(s -> s.getDeletingSince() == null).orElse(false);
        return on ? "only a manager can do that" : NOT_ON;
    }

    /** Someone the edition says is on this installation, and never a reserved tenant id. Without a
     * roster (a one-person edition) there is nobody else to add. */
    private boolean isKnownPerson(String profileId) {
        if (profileId == null || profileId.isBlank() || TenantScope.isReservedTenantId(profileId)) {
            return false;
        }
        ProfileRoster people = roster.getIfAvailable();
        return people != null && people.profiles().stream().map(Profile::id).anyMatch(profileId::equals);
    }

    private SpacePolicy policy() {
        return policy.getIfAvailable(() -> SpacePolicy.DEFAULT);
    }

    static String cleanName(String name) {
        if (name == null) {
            return null;
        }
        String clean = name.replaceAll("\\p{Cntrl}", " ").strip();
        return clean.isEmpty() || clean.length() > NAME_MAX ? null : clean;
    }
}

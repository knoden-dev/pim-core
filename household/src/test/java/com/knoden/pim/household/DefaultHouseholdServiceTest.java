package com.knoden.pim.household;

import com.knoden.pim.events.data.Household;
import com.knoden.pim.events.data.HouseholdInvite;
import com.knoden.pim.events.data.HouseholdRemovalNotice;
import com.knoden.pim.profile.Profile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The membership rules and what PIM says, ported from PIM's tests without its typed commands. */
class DefaultHouseholdServiceTest {

    private final HouseholdService service = new DefaultHouseholdService();
    private final List<Profile> roster = List.of(new Profile("sam", "Sam"), new Profile("alex", "Alex"),
            new Profile("jo", "Jo"), new Profile("pat", "Pat"));
    private final Household smiths = new Household(UUID.randomUUID(), "The Smiths", List.of("sam", "alex"), List.of("jo"), "sam");

    @Test
    void create_needsAShortNameAndNoCurrentHousehold() {
        assertThat(service.validateCreate("The Smiths", Optional.empty())).isNull();
        assertThat(service.validateCreate("", Optional.empty())).startsWith("give it a name");
        assertThat(service.validateCreate("x".repeat(61), Optional.empty())).contains("too long");
        assertThat(service.validateCreate("Another", Optional.of(smiths))).isEqualTo("you're already in The Smiths - leave it first");
    }

    private String invite(String typed, Optional<Household> current) {
        return service.validateInvite("sam", service.findProfile(typed, roster), typed, current);
    }

    @Test
    void invite_rules() {
        Optional<Household> in = Optional.of(smiths);
        assertThat(invite("pat", in)).isNull();
        assertThat(invite("PAT", in)).isNull();
        assertThat(invite("pat", Optional.empty())).startsWith("you're not in a household or team yet");
        assertThat(invite("", in)).startsWith("tell me who");
        assertThat(invite("nobody", in)).isEqualTo("I don't know anyone called nobody here");
        assertThat(invite("sam", in)).isEqualTo("you're already in The Smiths");
        assertThat(invite("Alex", in)).isEqualTo("Alex is already in The Smiths");
        assertThat(invite("jo", in)).isEqualTo("Jo is already invited");
    }

    @Test
    void anInvitation_isFoundByItsHousehold() {
        HouseholdInvite invite = new HouseholdInvite(smiths.id(), "The Smiths", "sam");

        assertThat(service.inviteTo(List.of(invite), smiths.id())).contains(invite);
        assertThat(service.inviteTo(List.of(invite), UUID.randomUUID())).isEmpty();
        assertThat(service.validateAccept(Optional.of(smiths))).isEqualTo("you're already in The Smiths - leave it first");
        assertThat(service.validateAccept(Optional.empty())).isNull();
    }

    @Test
    void leavingDeletes_onlyForTheLastMember() {
        assertThat(service.leavingDeletes("sam", smiths)).isFalse();
        assertThat(service.leavingDeletes("sam", new Household(smiths.id(), "Solo", List.of("sam"), List.of("jo"), "sam"))).isTrue();
        assertThat(service.validateLeave(Optional.empty())).isEqualTo("you're not in a household or team");
    }

    @Test
    void remove_rules() {
        Optional<Household> in = Optional.of(smiths);
        assertThat(service.validateRemove("sam", "alex", in, roster)).isNull();
        assertThat(service.validateRemove("alex", "sam", in, roster)).isEqualTo("only Sam can take people out of The Smiths");
        assertThat(service.validateRemove("sam", "pat", in, roster)).isEqualTo("they aren't in The Smiths");
        assertThat(service.validateRemove("sam", null, in, roster)).isEqualTo("they aren't in The Smiths");
        assertThat(service.validateRemove("sam", "sam", in, roster)).startsWith("that's you");
        assertThat(service.validateRemove("sam", "alex", Optional.empty(), roster)).isEqualTo("you're not in a household or team");
    }

    @Test
    void inviteNotice_isOneLine_howeverManyInvitations() {
        assertThat(service.inviteNotice(List.of(), roster)).isNull();
        assertThat(service.inviteNotice(List.of(new HouseholdInvite(smiths.id(), "The Smiths", "sam")), roster))
                .isEqualTo("Sam invited you to join The Smiths - see Household or team to answer.");
        assertThat(service.inviteNotice(List.of(new HouseholdInvite(smiths.id(), "A", "sam"),
                new HouseholdInvite(UUID.randomUUID(), "B", "alex")), roster)).startsWith("You have 2 invitations");
    }

    @Test
    void removalNotice_isOneLine() {
        assertThat(service.removalNotice(List.of(), roster)).isNull();
        assertThat(service.removalNotice(List.of(new HouseholdRemovalNotice(UUID.randomUUID(), "The Smiths", "alex")), roster))
                .isEqualTo("Just so you know - Alex took you out of The Smiths.");
        assertThat(service.removalNotice(List.of(new HouseholdRemovalNotice(UUID.randomUUID(), "The Smiths", "alex"),
                new HouseholdRemovalNotice(UUID.randomUUID(), "The Joneses", "pat")), roster))
                .isEqualTo("Just so you know - you were taken out of The Smiths and The Joneses.");
    }
}

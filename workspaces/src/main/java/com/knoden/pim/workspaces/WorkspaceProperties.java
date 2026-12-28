package com.knoden.pim.workspaces;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where workspaces and pimis live, and which pimis are trusted ({@code pim.workspaces.*}).
 * <p>
 * Bound two ways: once by {@link WorkspaceClasspathEnvironmentPostProcessor} directly off the
 * {@code Environment} (via {@code Binder}, before any Spring context exists - see that class's
 * Javadoc for why), and again as a normal {@code @ConfigurationProperties} bean for anything that
 * wants to read it after refresh.
 * <ul>
 *     <li>{@code dir} - holds one {@link WorkspaceManifest} file per workspace (e.g.
 *     {@code <dir>/work.properties}).</li>
 *     <li>{@code pimis-dir} - the shared pool every manifest's pimi ids resolve against; each
 *     {@code .pimi} lives there once (e.g. {@code <pimis-dir>/mail.pimi}), however many workspaces
 *     reference it.</li>
 *     <li>{@code additional-pimis-dirs} - optional further pools, searched in order after
 *     {@code pimis-dir}: e.g. the pimis an application ships with. Of the trusted builds of a
 *     pimi found in these folders, the newest that runs on this pim-core loads; at equal versions
 *     the first folder's, so a user's own build in {@code pimis-dir} wins. Every package still has
 *     to pass the trust check, wherever it was found.</li>
 *     <li>{@code selection-file} - optional; the saved choice of workspace
 *     ({@link WorkspaceSelectionPreferences}).</li>
 *     <li>{@code max-pimis} - optional; how many of a workspace's pimis load, {@value
 *     WorkspaceManifest#MAX_PIMIS} unless set, and never fewer: for a server that shows each person
 *     only some of its apps, so what it holds isn't what one nav bar must fit.</li>
 *     <li>{@code trusted.<pimi id>} - the SHA-256 (hex) of the one {@code .pimi} build allowed to
 *     load under that id. A pimi without an entry, or whose file doesn't match, is refused.</li>
 *     <li>{@code installed-trust-file} - optional; the checksums of pimis installed from a verified
 *     catalog ({@code catalog.InstalledPimiTrust}). A pimi loads if its file matches its
 *     {@code trusted.<id>} or its entry there.</li>
 *     <li>{@code catalog.public-keys} - the publishers' catalog keys (base64 X.509, P-256); with none,
 *     no catalog is read and nothing can be installed from one.</li>
 *     <li>{@code catalog.dir} - where the accepted catalog is kept.</li>
 *     <li>{@code licence.public-keys} - the keys licences for paid pimis are signed with (base64
 *     X.509, P-256), never the catalog's; with none, no licence is accepted and no paid pimi can be
 *     installed.</li>
 *     <li>{@code licence.dir} - where imported licences are kept.</li>
 * </ul>
 * Unlike upstream PIM there are no default folders (upstream used {@code ~/.pim/...}): nothing is
 * loaded until the application sets {@code dir} and at least one pimi folder, so a server never
 * picks up code from its service account's home folder by accident.
 */
@ConfigurationProperties(prefix = "pim.workspaces")
public class WorkspaceProperties {
    private boolean enabled = true;
    private String dir;
    private String pimisDir;
    private List<String> additionalPimisDirs = new ArrayList<>();
    private String selectionFile;
    private String installedTrustFile;
    private int maxPimis = WorkspaceManifest.MAX_PIMIS;
    private Map<String, String> trusted = new LinkedHashMap<>();
    private final Catalog catalog = new Catalog();
    private final Licence licence = new Licence();

    /** {@code pim.workspaces.catalog.*}: see the class comment. */
    public static class Catalog {
        private List<String> publicKeys = new ArrayList<>();
        private String dir;

        public List<String> getPublicKeys() {
            return publicKeys;
        }

        public void setPublicKeys(List<String> publicKeys) {
            this.publicKeys = publicKeys;
        }

        public String getDir() {
            return dir;
        }

        public void setDir(String dir) {
            this.dir = dir;
        }
    }

    public Catalog getCatalog() {
        return catalog;
    }

    /** {@code pim.workspaces.licence.*}: see the class comment. */
    public static class Licence {
        private List<String> publicKeys = new ArrayList<>();
        private String dir;

        public List<String> getPublicKeys() {
            return publicKeys;
        }

        public void setPublicKeys(List<String> publicKeys) {
            this.publicKeys = publicKeys;
        }

        public String getDir() {
            return dir;
        }

        public void setDir(String dir) {
            this.dir = dir;
        }
    }

    public Licence getLicence() {
        return licence;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getDir() {
        return dir;
    }

    public void setDir(String dir) {
        this.dir = dir;
    }

    public String getPimisDir() {
        return pimisDir;
    }

    public void setPimisDir(String pimisDir) {
        this.pimisDir = pimisDir;
    }

    public List<String> getAdditionalPimisDirs() {
        return additionalPimisDirs;
    }

    public void setAdditionalPimisDirs(List<String> additionalPimisDirs) {
        this.additionalPimisDirs = additionalPimisDirs;
    }

    /** {@code pimis-dir}, then {@code additional-pimis-dirs}, in search order; blank entries skipped. */
    public List<String> pimiSearchPath() {
        List<String> dirs = new ArrayList<>();
        if (pimisDir != null && !pimisDir.isBlank()) {
            dirs.add(pimisDir);
        }
        additionalPimisDirs.stream().filter(dir -> dir != null && !dir.isBlank()).forEach(dirs::add);
        return dirs;
    }

    public String getSelectionFile() {
        return selectionFile;
    }

    public void setSelectionFile(String selectionFile) {
        this.selectionFile = selectionFile;
    }

    public String getInstalledTrustFile() {
        return installedTrustFile;
    }

    public void setInstalledTrustFile(String installedTrustFile) {
        this.installedTrustFile = installedTrustFile;
    }

    /** How many pimis load; at least {@value WorkspaceManifest#MAX_PIMIS}, whatever is set. */
    public int getMaxPimis() {
        return Math.max(WorkspaceManifest.MAX_PIMIS, maxPimis);
    }

    public void setMaxPimis(int maxPimis) {
        this.maxPimis = maxPimis;
    }

    public Map<String, String> getTrusted() {
        return trusted;
    }

    public void setTrusted(Map<String, String> trusted) {
        this.trusted = trusted;
    }
}

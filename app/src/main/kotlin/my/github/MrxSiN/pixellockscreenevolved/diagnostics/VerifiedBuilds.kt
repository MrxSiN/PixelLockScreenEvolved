package my.github.MrxSiN.pixellockscreenevolved.diagnostics

/**
 * The system builds this module was tried on, as `Build.ID` names them.
 *
 * Nothing is refused on any other build: each feature is still checked on its
 * own ([ContractAnalyzer]) and stopped if it keeps failing ([FeatureFaults]).
 * Knowing the build only lets the compatibility page say whether what it shows
 * was seen working, or is the module finding its way on a build it has not met.
 * HOOK_NOTES.md records what was read off each, and `HostCompatibilityTest`
 * checks every contract against the builds recorded under
 * `src/test/resources/hosts/` (all of them, except `CP2A.260805.005`, which
 * was verified before descriptions were recorded, and `CP3A.260905.009`,
 * `CP3A.261005.005` and `CP4A.261105.040.A1`, whose descriptions predate the
 * double tap, the wallpaper preview and the charge's indication line contracts
 * respectively and cannot be captured again).
 */
object VerifiedBuilds {

    private val builds = setOf(
        "CP2A.260805.005",
        "CP3A.260905.009",
        "CP3A.261005.005",
        "CP4A.261105.040.A1",
        "CP4A.261205.008.B2",
    )

    fun isVerified(build: String): Boolean = build in builds
}

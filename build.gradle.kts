
plugins {
    id("com.gtnewhorizons.gtnhconvention")
}

// Explicit version for the 1.7.10 port; prevents NO-GIT-TAG-SET when built
// outside a tagged git checkout.
version = "1.2.1-gtnh"
ext["modVersion"] = "1.2.1-gtnh"

package com.branchphotovault
import com.branchphotovault.data.update.GithubReleaseUpdater
import org.junit.Assert.*
import org.junit.Test
class UpdateRecoveryTest {
    @Test fun replacesObsoleteDownloadEvenIfPreviouslyVerified() {
        assertTrue(GithubReleaseUpdater.shouldDiscardPending("v1.4.11", "v1.4.12", false))
        assertTrue(GithubReleaseUpdater.shouldDiscardPending("v1.4.12-beta.1", "v1.4.12-beta.2", false))
        assertTrue(GithubReleaseUpdater.shouldDiscardPending("v1.4.12-beta.1", "v1.4.12", false))
        assertTrue(GithubReleaseUpdater.shouldDiscardPending("v1.4.12", "v1.4.12", false))
        assertFalse(GithubReleaseUpdater.shouldDiscardPending("v1.4.12", "v1.4.12", true))
        assertFalse(GithubReleaseUpdater.shouldDiscardPending("v1.4.12-beta.1", "v1.4.11", false))
    }
    @Test fun betaOrdering() {
        assertEquals(1, GithubReleaseUpdater.compareVersions("v1.4.12-beta.1", "1.4.11"))
        assertEquals(1, GithubReleaseUpdater.compareVersions("v1.4.12-beta.2", "1.4.12-beta.1"))
        assertEquals(-1, GithubReleaseUpdater.compareVersions("v1.4.12-beta.1", "1.4.12"))
    }
}

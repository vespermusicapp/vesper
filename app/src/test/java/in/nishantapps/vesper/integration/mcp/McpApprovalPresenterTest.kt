package `in`.nishantapps.vesper.integration.mcp

import org.junit.Assert.*
import org.junit.Test

class McpApprovalPresenterTest {
    @Test fun setupRequiresBothPermissions() {
        assertFalse(McpPermissions(false,false).ready)
        assertFalse(McpPermissions(true,false).ready)
        assertFalse(McpPermissions(false,true).ready)
        assertTrue(McpPermissions(true,true).ready)
    }

    @Test fun oldAdminAndClientCredentialsAreNotDeviceCredentials() {
        assertFalse(deviceCredentialPattern.matches("a".repeat(64)))
        assertFalse(deviceCredentialPattern.matches("vesper-v1.admin.somehost."+"a".repeat(64)))
        assertTrue(deviceCredentialPattern.matches("vesper-device-v1."+"A".repeat(43)))
    }
    @Test fun foregroundDoesNotDuplicateInAppPrompts() {
        assertNull(backgroundApprovalTarget(true, "oauth", "browser"))
    }
    @Test fun browserPairingWorksEvenWithoutAnActiveOAuthRequest() {
        assertEquals(ApprovalTarget(ApprovalKind.BROWSER,"browser"), backgroundApprovalTarget(false,null,"browser"))
    }
    @Test fun oauthIsReviewedFirstThenPairingRemains() {
        assertEquals(ApprovalTarget(ApprovalKind.OAUTH,"oauth"), backgroundApprovalTarget(false,"oauth","browser"))
        assertEquals(ApprovalTarget(ApprovalKind.BROWSER,"browser"), backgroundApprovalTarget(false,null,"browser"))
        assertNull(backgroundApprovalTarget(false,null,null))
    }
}

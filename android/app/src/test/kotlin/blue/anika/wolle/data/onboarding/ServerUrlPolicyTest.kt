package blue.anika.wolle.data.onboarding

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerUrlPolicyTest {
    private fun classify(url: String) = ServerUrlPolicy.classify(url)

    @Test
    fun `https is always secure`() {
        assertEquals(ServerUrlSecurity.Secure, classify("https://wolle.example.org"))
        assertEquals(ServerUrlSecurity.Secure, classify("https://192.168.1.5:8443/"))
    }

    @Test
    fun `http to home-network and loopback hosts needs a warning but is allowed`() {
        for (url in
            listOf(
                "http://localhost:8000",
                "http://10.0.2.2:8000",
                "http://192.168.1.20",
                "http://10.1.2.3:8080",
                "http://172.16.0.9",
                "http://172.31.255.1",
                "http://169.254.1.1",
                "http://100.101.102.103",
                "http://nas",
                "http://wolle.local",
                "http://wolle.lan:8000",
                "http://wolle.home.arpa",
                "http://[::1]:8000",
                "http://[fd12:3456::1]",
            )) {
            assertEquals(url, ServerUrlSecurity.LocalCleartext, classify(url))
        }
    }

    @Test
    fun `http to a host on the internet is refused`() {
        for (url in
            listOf(
                "http://wolle.example.org",
                "http://8.8.8.8",
                "http://172.32.0.1",
                "http://192.169.1.1",
                "http://100.128.0.1",
                "http://example.com:8080/app",
            )) {
            assertEquals(url, ServerUrlSecurity.PublicCleartext, classify(url))
        }
    }

    @Test
    fun `anything else is invalid`() {
        assertEquals(ServerUrlSecurity.Invalid, classify("ftp://example.org"))
        assertEquals(ServerUrlSecurity.Invalid, classify("not a url"))
        assertEquals(ServerUrlSecurity.Invalid, classify(""))
    }
}

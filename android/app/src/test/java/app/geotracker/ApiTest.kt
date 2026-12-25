package app.geotracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApiTest {
    @Test fun addsMissingScheme() = assertEquals("https://geo.example.com", Api.normalizeServer("geo.example.com"))

    @Test fun keepsHttpAndPort() = assertEquals("http://192.168.1.5:8080", Api.normalizeServer("http://192.168.1.5:8080/"))

    @Test fun repairsSwallowedSlash() {
        assertEquals("https://geo.example.com", Api.normalizeServer("https:/geo.example.com"))
        assertEquals("https://geo.example.com", Api.normalizeServer("https:geo.example.com"))
    }

    @Test fun dropsSpacesAndTrailingSlashes() = assertEquals("https://geo.example.com/app", Api.normalizeServer("  https://geo.example.com/app// "))

    @Test fun rejectsBareScheme() {
        assertNull(Api.normalizeServer("https://"))
        assertNull(Api.normalizeServer("   "))
    }

    @Test fun onlyHomeNetworksArePrivate() {
        for (h in listOf("10.0.0.5", "192.168.1.5", "172.16.0.1", "172.31.255.1", "127.0.0.1", "169.254.1.1", "100.64.0.1", "100.127.9.9", "localhost", "nas.local", "[::1]", "fd12::1"))
            assertEquals(h, true, Api.isPrivateHost(h))
        for (h in listOf("100.1.2.3", "100.128.0.1", "172.32.0.1", "8.8.8.8", "10.example.com", "192.168.evil.com", "geo.example.com", "2001:db8::1", null))
            assertEquals(h ?: "null", false, Api.isPrivateHost(h))
    }
}

package de.pandale.den.android.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderResolutionTest {
    private val openKeychain = SshKeyProvider("org.sufficientlysecure.keychain", ".remote.SshAuthenticationService", "OpenKeychain")
    private val sshKey = SshKeyProvider("com.example.sshkeys", ".SshAgentService", "SSH key app")

    @Test
    fun noProvidersMeansNone() {
        assertEquals(ProviderResolution.None, resolveProvider(emptyList(), null))
        assertEquals(ProviderResolution.None, resolveProvider(emptyList(), "com.example.sshkeys"))
    }

    @Test
    fun singleProviderIsUsedAutomatically() {
        val resolution = resolveProvider(listOf(openKeychain), null)
        assertEquals(ProviderResolution.Use(openKeychain), resolution)
    }

    @Test
    fun multipleProvidersRequireAChoice() {
        val resolution = resolveProvider(listOf(openKeychain, sshKey), null)
        assertEquals(
            ProviderResolution.Choose(listOf(openKeychain, sshKey)),
            resolution,
        )
    }

    @Test
    fun requestedPackagePicksThatProvider() {
        val resolution = resolveProvider(listOf(openKeychain, sshKey), "com.example.sshkeys")
        assertEquals(ProviderResolution.Use(sshKey), resolution)
    }

    @Test
    fun requestedPackageWinsEvenWithOneProvider() {
        val resolution = resolveProvider(listOf(sshKey), "com.example.sshkeys")
        assertEquals(ProviderResolution.Use(sshKey), resolution)
    }

    @Test
    fun unknownRequestedPackageFallsBackToChoice() {
        val resolution = resolveProvider(listOf(openKeychain, sshKey), "com.example.gone")
        assertTrue(resolution is ProviderResolution.Choose)
    }

    @Test
    fun unknownRequestedPackageWithOneProviderUsesIt() {
        val resolution = resolveProvider(listOf(openKeychain), "com.example.gone")
        assertEquals(ProviderResolution.Use(openKeychain), resolution)
    }

    @Test
    fun emptyRequestedPackageBehavesAsNoRequest() {
        val resolution = resolveProvider(listOf(openKeychain, sshKey), "")
        assertTrue(resolution is ProviderResolution.Choose)
    }
}

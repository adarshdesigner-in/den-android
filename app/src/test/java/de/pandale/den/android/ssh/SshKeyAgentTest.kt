package de.pandale.den.android.ssh

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.os.Looper
import android.os.Parcel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.openintents.ssh.authentication.ISshAuthenticationService
import org.openintents.ssh.authentication.SshAuthenticationApiError
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SshKeyAgentTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val agent = SshKeyAgent(context)

    private fun resultIntent(code: Int): Intent {
        return Intent().putExtra("result_code", code)
    }

    @Test
    fun errorParcelableRoundTripsThroughParcel() {
        val original = SshAuthenticationApiError(
            SshAuthenticationApiError.NO_SUCH_KEY,
            "no such key",
        )
        val parcel = Parcel.obtain()
        try {
            original.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val restored = SshAuthenticationApiError.CREATOR.createFromParcel(parcel)
            assertEquals(SshAuthenticationApiError.NO_SUCH_KEY, restored.error)
            assertEquals("no such key", restored.message)
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun successResultDoesNotThrow() {
        agent.checkResult(resultIntent(1))
    }

    @Test
    fun errorResultWithApiErrorCarriesTheProviderMessage() {
        val intent = resultIntent(0).putExtra(
            "error",
            SshAuthenticationApiError(SshAuthenticationApiError.INTERNAL_ERROR, "signing failed"),
        )
        try {
            agent.checkResult(intent)
            fail("expected SshKeyException")
        } catch (error: SshKeyException) {
            assertTrue(error.message!!.contains("signing failed"))
            assertTrue(error.message!!.contains("code ${SshAuthenticationApiError.INTERNAL_ERROR}"))
        }
    }

    @Test
    fun errorResultWithoutExtraGivesAFallbackMessage() {
        try {
            agent.checkResult(resultIntent(0))
            fail("expected SshKeyException")
        } catch (error: SshKeyException) {
            assertTrue(error.message!!.contains("error result 0"))
        }
    }

    @Test
    fun userInteractionResultThrowsWithThePendingIntent() {
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent("org.openintents.ssh.action.SELECT_KEY"),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val intent = resultIntent(2).putExtra("intent", pendingIntent)
        try {
            agent.checkResult(intent)
            fail("expected SshKeyUserInteractionRequired")
        } catch (error: SshKeyUserInteractionRequired) {
            assertEquals(pendingIntent, error.pendingIntent)
        }
    }

    @Test
    fun userInteractionResultWithoutPendingIntentIsAnError() {
        try {
            agent.checkResult(resultIntent(2))
            fail("expected SshKeyException")
        } catch (error: SshKeyException) {
            assertTrue(error.message!!.contains("no pending intent"))
        }
    }

    @Test
    fun readErrorMessageSurvivesAnUnreadableExtra() {
        val intent = resultIntent(0).putExtra("error", "not a parcelable")
        val message = agent.readErrorMessage(intent)
        assertTrue(message.contains("error result 0"))
    }

    @Test
    fun bindWithoutProvidersFailsWithInstallHint() = kotlinx.coroutines.runBlocking {
        val noProviders = SshKeyAgent(context) { emptyList() }
        try {
            noProviders.bind()
            fail("expected SshKeyException")
        } catch (error: SshKeyException) {
            assertTrue(error.message!!.contains("No SSH key app found"))
            assertTrue(error.message!!.contains("OpenKeychain"))
        }
    }

    @Test
    fun bindWithSeveralProvidersRequiresAChoice() = kotlinx.coroutines.runBlocking {
        val providers = listOf(
            SshKeyProvider("org.sufficientlysecure.keychain", ".remote.SshAuthenticationService", "OpenKeychain"),
            SshKeyProvider("com.example.sshkeys", ".SshAgentService", "SSH key app"),
        )
        val agent = SshKeyAgent(context) { providers }
        try {
            agent.bind()
            fail("expected ProviderChoiceRequired")
        } catch (error: ProviderChoiceRequired) {
            assertEquals(providers, error.providers)
        }
    }

    @Test
    fun bindWithRequestedPackageDoesNotAskForAChoice() = kotlinx.coroutines.runBlocking {
        val providers = listOf(
            SshKeyProvider("org.sufficientlysecure.keychain", ".remote.SshAuthenticationService", "OpenKeychain"),
            SshKeyProvider("com.example.sshkeys", ".SshAgentService", "SSH key app"),
        )
        val resolution = resolveProvider(providers, "com.example.sshkeys")
        assertTrue(resolution is ProviderResolution.Use)
        assertEquals("com.example.sshkeys", (resolution as ProviderResolution.Use).provider.packageName)
    }

    @Test
    fun disconnectedServiceCanBindAgain() = kotlinx.coroutines.runBlocking {
        val fakeContext = FakeSshContext(RuntimeEnvironment.getApplication())
        val provider = SshKeyProvider(
            "com.example.sshkeys",
            ".SshAgentService",
            "SSH key app",
        )
        val agent = SshKeyAgent(fakeContext) { listOf(provider) }
        val component = ComponentName(provider.packageName, provider.serviceName)
        val binder = object : ISshAuthenticationService.Stub() {
            override fun execute(request: Intent): Intent = resultIntent(1)
        }

        val first = async { agent.bind() }
        awaitCondition { fakeContext.serviceConnection != null }
        fakeContext.serviceConnection!!.onServiceConnected(component, binder)
        awaitDeferred(first)
        assertEquals(provider, agent.boundProvider)

        fakeContext.serviceConnection!!.onServiceDisconnected(component)
        assertNull(agent.boundProvider)

        val second = async { agent.bind() }
        awaitCondition { fakeContext.bindCount == 2 && fakeContext.serviceConnection != null }
        fakeContext.serviceConnection!!.onServiceConnected(component, binder)
        awaitDeferred(second)

        assertEquals(2, fakeContext.bindCount)
        assertEquals(provider, agent.boundProvider)
        agent.unbind()
        assertNull(agent.boundProvider)
    }

    @Test
    fun listProvidersReturnsWhatTheResolverSees() {
        val providers = listOf(
            SshKeyProvider("com.example.sshkeys", ".SshAgentService", "SSH key app"),
        )
        val agent = SshKeyAgent(context) { providers }
        assertEquals(providers, agent.listProviders())
        assertTrue(agent.isAvailable())
    }

    @Test
    fun isAvailableIsFalseWithoutProviders() {
        val agent = SshKeyAgent(context) { emptyList() }
        assertTrue(!agent.isAvailable())
    }

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(5_000) {
            while (!condition()) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
        }
    }

    private suspend fun awaitDeferred(job: Deferred<Unit>) {
        withTimeout(5_000) {
            while (!job.isCompleted) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
        }
        job.await()
    }

    private class FakeSshContext(context: Context) : ContextWrapper(context) {
        var serviceConnection: ServiceConnection? = null
        var bindCount = 0

        override fun bindService(
            intent: Intent,
            connection: ServiceConnection,
            flags: Int,
        ): Boolean {
            serviceConnection = connection
            bindCount += 1
            return true
        }

        override fun unbindService(connection: ServiceConnection) {
            if (serviceConnection === connection) {
                serviceConnection = null
            }
        }
    }
}

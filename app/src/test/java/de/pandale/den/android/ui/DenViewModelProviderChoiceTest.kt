package de.pandale.den.android.ui

import android.content.Context
import androidx.lifecycle.ViewModelStore
import de.pandale.den.android.ssh.SshKeyAgent
import de.pandale.den.android.ssh.SshKeyStore
import de.pandale.den.android.ssh.SshKeyProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DenViewModelProviderChoiceTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private val providers = listOf(
        SshKeyProvider(
            "org.sufficientlysecure.keychain",
            ".remote.SshAuthenticationService",
            "OpenKeychain",
        ),
        SshKeyProvider("com.example.sshkeys", ".SshAgentService", "SSH key app"),
    )

    private suspend fun awaitUntil(timeoutMs: Long = 5000, condition: (DenUiState) -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition(viewModelState())) return
            delay(20)
        }
        throw AssertionError("condition not met within ${timeoutMs}ms: ${viewModelState()}")
    }

    private lateinit var viewModel: DenViewModel
    private fun viewModelState(): DenUiState = viewModel.state.value

    private fun newViewModel(store: ViewModelStore, resolverProviders: List<SshKeyProvider>): DenViewModel {
        val agent = SshKeyAgent(context) { resolverProviders }
        return DenViewModel(
            sshKeyAgent = agent,
            sshKeyStore = SshKeyStore(context),
        ).also { viewModel = it }.also { store.put("vm", it) }
    }

    @Test
    fun severalProvidersSurfaceAChoiceInState() = runBlocking {
        val store = ViewModelStore()
        newViewModel(store, providers)
        try {
            viewModel.selectSshKey()
            awaitUntil { it.sshKeyProviders.size == 2 }
            assertEquals(providers, viewModelState().sshKeyProviders)
            assertEquals(null, viewModelState().connectError)
        } finally {
            store.clear()
        }
    }

    @Test
    fun noProvidersSurfaceAnError() = runBlocking {
        val store = ViewModelStore()
        newViewModel(store, emptyList())
        try {
            viewModel.selectSshKey()
            awaitUntil { it.connectError != null }
            assertTrue(viewModelState().connectError!!.contains("No SSH key app found"))
            assertTrue(viewModelState().sshKeyProviders.isEmpty())
        } finally {
            store.clear()
        }
    }

    @Test
    fun choosingAProviderClearsTheChoiceList() = runBlocking {
        val store = ViewModelStore()
        newViewModel(store, providers)
        try {
            viewModel.selectSshKey()
            awaitUntil { it.sshKeyProviders.size == 2 }
            viewModel.onSshProviderChosen("com.example.sshkeys")
            assertTrue(viewModelState().sshKeyProviders.isEmpty())
        } finally {
            store.clear()
        }
    }

    @Test
    fun cancelClearsTheChoiceList() = runBlocking {
        val store = ViewModelStore()
        newViewModel(store, providers)
        try {
            viewModel.selectSshKey()
            awaitUntil { it.sshKeyProviders.size == 2 }
            viewModel.cancelProviderChoice()
            assertTrue(viewModelState().sshKeyProviders.isEmpty())
        } finally {
            store.clear()
        }
    }
}

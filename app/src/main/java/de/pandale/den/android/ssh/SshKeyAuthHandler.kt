package de.pandale.den.android.ssh

import org.connectbot.sshlib.AuthHandler
import org.connectbot.sshlib.AuthPublicKey
import org.connectbot.sshlib.KeyboardInteractiveCallback

fun interface SshKeySigner {
    suspend fun sign(keyId: String, data: ByteArray): ByteArray
}

class SshKeyAuthHandler(
    private val signer: SshKeySigner,
    private val keyEntry: SshKeyEntry,
) : AuthHandler {
    private var signatureRequested = false

    private val keyName: String
        get() = keyEntry.description.ifEmpty { keyEntry.keyId }

    override suspend fun onPublicKeysNeeded(): List<AuthPublicKey> {
        return listOf(
            AuthPublicKey(keyEntry.publicKeyType, keyEntry.publicKeyBlob),
        )
    }

    override suspend fun onSignatureRequest(key: AuthPublicKey, dataToSign: ByteArray): ByteArray {
        if (!key.publicKeyBlob.contentEquals(keyEntry.publicKeyBlob)) {
            throw SshKeyException("Signature requested for unknown key")
        }
        signatureRequested = true
        return signer.sign(keyEntry.keyId, dataToSign)
    }

    override suspend fun onKeyboardInteractivePrompt(
        name: String,
        instruction: String,
        prompts: List<KeyboardInteractiveCallback.Prompt>,
    ): List<String> {
        throw SshKeyException(rejectionMessage())
    }

    override suspend fun onPasswordNeeded(): String {
        throw SshKeyException(rejectionMessage())
    }

    private fun rejectionMessage(): String = if (signatureRequested) {
        "SSH server rejected the signed publickey request for key '$keyName' " +
            "(signature was sent but not accepted)"
    } else {
        "SSH server did not accept the public key '$keyName' " +
            "(not authorized or publickey auth disabled)"
    }
}

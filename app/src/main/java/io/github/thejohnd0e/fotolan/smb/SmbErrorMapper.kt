package io.github.thejohnd0e.fotolan.smb

import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.smbj.session.SMB2GuestSigningRequiredException
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import java.io.EOFException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException

/** Classifies SMBJ and network errors so a wrong password and an offline NAS never look alike. */
object SmbErrorMapper {
    private val authStatuses = setOf(
        0xC000006DL, // LOGON_FAILURE
        0xC000006AL, // WRONG_PASSWORD
        0xC0000064L, // NO_SUCH_USER
        0xC000006EL, // ACCOUNT_RESTRICTION
        0xC000006FL, // INVALID_LOGON_HOURS
        0xC0000070L, // INVALID_WORKSTATION
        0xC0000071L, // PASSWORD_EXPIRED
        0xC0000072L, // ACCOUNT_DISABLED
        0xC0000193L, // ACCOUNT_EXPIRED
        0xC0000224L, // PASSWORD_MUST_CHANGE
        0xC0000234L, // ACCOUNT_LOCKED_OUT
        0xC000015BL, // LOGON_TYPE_NOT_GRANTED
    )
    private val missingStatuses = setOf(
        0xC000000FL, // NO_SUCH_FILE
        0xC0000033L, // OBJECT_NAME_INVALID
        0xC0000034L, // OBJECT_NAME_NOT_FOUND
        0xC000003AL, // OBJECT_PATH_NOT_FOUND
        0xC0000056L, // DELETE_PENDING
        0xC00000BAL, // FILE_IS_A_DIRECTORY
        0xC00000CCL, // BAD_NETWORK_NAME (share does not exist)
        0xC0000103L, // NOT_A_DIRECTORY
        0xC0000225L, // NOT_FOUND
    )
    private val deniedStatuses = setOf(
        0xC0000022L, // ACCESS_DENIED
        0xC00000CAL, // NETWORK_ACCESS_DENIED
    )
    private val unreachableStatuses = setOf(
        0xC00000B5L, // IO_TIMEOUT
        0xC00000BEL, // BAD_NETWORK_PATH
        0xC00000C9L, // NETWORK_NAME_DELETED
        0xC0000203L, // USER_SESSION_DELETED
        0xC000020CL, // CONNECTION_DISCONNECTED
        0xC000020DL, // CONNECTION_RESET
        0xC000023CL, // NETWORK_UNREACHABLE
        0xC000023DL, // HOST_UNREACHABLE
        0xC000035CL, // NETWORK_SESSION_EXPIRED
    )

    fun map(error: Throwable): LibraryFailure {
        val chain = generateSequence(error) { it.cause }.take(MAX_CAUSE_DEPTH).toList()
        for (e in chain) {
            when (e) {
                is LibraryException -> return e.failure
                // The server made us a guest but signing is required: credentials problem, not network.
                is SMB2GuestSigningRequiredException -> return LibraryFailure.AUTH
                is SMBApiException -> return mapStatus(e.statusCode, e.failedCommand)
                is UnknownHostException, is SocketException, is SocketTimeoutException,
                is TimeoutException, is EOFException -> return LibraryFailure.UNREACHABLE
            }
        }
        return if (chain.any { it is TransportException }) LibraryFailure.UNREACHABLE else LibraryFailure.IO
    }

    private fun mapStatus(status: Long, command: SMB2MessageCommandCode?): LibraryFailure = when {
        status in unreachableStatuses -> LibraryFailure.UNREACHABLE
        // Any failure while setting up the session is an authentication problem.
        command == SMB2MessageCommandCode.SMB2_SESSION_SETUP || status in authStatuses -> LibraryFailure.AUTH
        status in missingStatuses -> LibraryFailure.MISSING
        status in deniedStatuses -> LibraryFailure.DENIED
        else -> LibraryFailure.IO
    }

    private const val MAX_CAUSE_DEPTH = 16
}

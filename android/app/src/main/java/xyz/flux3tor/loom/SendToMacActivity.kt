package xyz.flux3tor.loom

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import xyz.flux3tor.loom.networking.LoomSyncService
import xyz.flux3tor.loom.networking.SelectedTextResult
import xyz.flux3tor.loom.networking.sendSelectedText

class SendToMacActivity : ComponentActivity() {
    private val connectedService = CompletableDeferred<LoomSyncService?>()

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            connectedService.complete((binder as? LoomSyncService.LocalBinder)?.service)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            connectedService.complete(null)
        }

        override fun onBindingDied(name: ComponentName) {
            connectedService.complete(null)
        }

        override fun onNullBinding(name: ComponentName) {
            connectedService.complete(null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        if (savedInstanceState != null ||
            intent.action != Intent.ACTION_PROCESS_TEXT ||
            intent.type != "text/plain"
        ) {
            finish()
            return
        }

        val text = runCatching {
            intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
        }.getOrNull()

        if (text.isNullOrEmpty()) {
            showResult(R.string.selection_empty)
            finish()
            return
        }

        lifecycleScope.launch {
            var bindingAttempted = false
            try {
                bindingAttempted = true
                val bound = bindService(
                    Intent(this@SendToMacActivity, LoomSyncService::class.java),
                    connection,
                    0
                )
                val service = if (bound) {
                    withTimeoutOrNull(2_500) { connectedService.await() }
                } else null

                val runtime = service?.runtime?.value
                if (runtime == null) {
                    showResult(R.string.selection_sync_stopped)
                    return@launch
                }

                val enabled = getSharedPreferences(
                    "xyz.flux3tor.loom.settings", Context.MODE_PRIVATE
                ).getBoolean("clipboardEnabled", true)

                val result = sendSelectedText(
                    text = text,
                    enabled = enabled,
                    status = runtime.connectionManager.connectionStatus.value,
                    sender = runtime.connectionManager
                )

                showResult(
                    when (result) {
                        SelectedTextResult.SENT -> R.string.selection_sent
                        SelectedTextResult.EMPTY -> R.string.selection_empty
                        SelectedTextResult.DISABLED -> R.string.selection_disabled
                        SelectedTextResult.OFFLINE -> R.string.selection_offline
                        SelectedTextResult.TOO_LARGE -> R.string.selection_too_large
                        SelectedTextResult.FAILED -> R.string.selection_failed
                    }
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showResult(R.string.selection_failed)
            } finally {
                if (bindingAttempted) runCatching { unbindService(connection) }
                finish()
            }
        }
    }

    private fun showResult(message: Int) {
        if (!isFinishing && !isDestroyed) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }
}

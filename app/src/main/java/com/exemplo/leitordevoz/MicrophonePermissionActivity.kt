package com.exemplo.leitordevoz

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle

class MicrophonePermissionActivity : Activity() {
    private var dialog: AlertDialog? = null
    private var receiverRegistrado = false

    private val serviceStoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == LeitorAccessibilityService.ACTION_ACCESSIBILITY_STOPPED) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = IntentFilter(LeitorAccessibilityService.ACTION_ACCESSIBILITY_STOPPED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(serviceStoppedReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(serviceStoppedReceiver, filter)
        }
        receiverRegistrado = true

        if (!LeitorAccessibilityService.estaConectado) {
            finish()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            enviarResultado(permissaoConcedida = true)
            finish()
            return
        }
        mostrarExplicacao()
    }

    private fun mostrarExplicacao() {
        dialog = AlertDialog.Builder(this)
            .setTitle(R.string.microphone_permission_title)
            .setMessage(R.string.microphone_permission_explanation)
            .setNegativeButton(R.string.action_not_now) { _, _ ->
                enviarResultado(permissaoConcedida = false)
                finish()
            }
            .setPositiveButton(R.string.action_continue) { _, _ ->
                requestPermissions(
                    arrayOf(Manifest.permission.RECORD_AUDIO),
                    REQUEST_MICROPHONE,
                )
            }
            .setOnCancelListener {
                enviarResultado(permissaoConcedida = false)
                finish()
            }
            .create()
            .also { it.show() }
    }

    @Deprecated("Usa o callback de permissão compatível com a API mínima do projeto.")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_MICROPHONE) return
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        enviarResultado(granted)
        finish()
    }

    private fun enviarResultado(permissaoConcedida: Boolean) {
        sendBroadcast(
            Intent(LeitorAccessibilityService.ACTION_MICROPHONE_PERMISSION_RESULT)
                .setPackage(packageName)
                .putExtra(
                    LeitorAccessibilityService.EXTRA_MICROPHONE_PERMISSION_GRANTED,
                    permissaoConcedida,
                ),
        )
    }

    override fun onDestroy() {
        dialog?.dismiss()
        dialog = null
        if (receiverRegistrado) {
            unregisterReceiver(serviceStoppedReceiver)
            receiverRegistrado = false
        }
        super.onDestroy()
    }

    private companion object {
        const val REQUEST_MICROPHONE = 1
    }
}

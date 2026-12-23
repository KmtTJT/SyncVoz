package com.exemplo.leitordevoz

import android.app.Activity
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var accessibilityStatus: TextView
    private lateinit var selectionStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setBackgroundColor(getColor(R.color.background))
        }

        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 24f
            setTextColor(getColor(R.color.text))
        }
        content.addView(
            title,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val message = TextView(this).apply {
            text = getString(R.string.phase_one_intro)
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.text))
            setPadding(0, 16, 0, 0)
        }
        content.addView(
            message,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val permissionButton = Button(this).apply {
            text = getString(R.string.action_overlay_permission)
            setOnClickListener { abrirPermissaoSobreposicao() }
        }
        content.addView(
            permissionButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = 24 },
        )

        val startButton = Button(this).apply {
            text = getString(R.string.action_show_bubble)
            setOnClickListener { mostrarOuEsconderBolinha() }
        }
        content.addView(
            startButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = 12 },
        )

        val accessibilityButton = Button(this).apply {
            text = getString(R.string.action_accessibility_settings)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        content.addView(
            accessibilityButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = 12 },
        )

        status = TextView(this).apply {
            text = if (Settings.canDrawOverlays(this@MainActivity)) {
                getString(R.string.status_overlay_allowed)
            } else {
                getString(R.string.status_overlay_needed)
            }
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.text))
            setPadding(0, 16, 0, 0)
        }
        content.addView(status)

        accessibilityStatus = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.text))
            setPadding(0, 8, 0, 0)
        }
        content.addView(accessibilityStatus)

        selectionStatus = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.text))
            setPadding(0, 12, 0, 0)
        }
        content.addView(selectionStatus)

        setContentView(ScrollView(this).apply { addView(content) })
        atualizarStatus()
    }

    override fun onResume() {
        super.onResume()
        atualizarStatus()
    }

    private fun atualizarStatus() {
        if (!::status.isInitialized) return

        status.text = if (Settings.canDrawOverlays(this)) {
            getString(R.string.status_overlay_allowed)
        } else {
            getString(R.string.status_overlay_needed)
        }
        accessibilityStatus.text = if (isAccessibilityServiceEnabled()) {
            getString(R.string.status_accessibility_enabled)
        } else {
            getString(R.string.status_accessibility_needed)
        }
        selectionStatus.text = getSelectionStatus()
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val manager = getSystemService(AccessibilityManager::class.java) ?: return false
        return manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK,
        ).any { service ->
            val info = service.resolveInfo.serviceInfo
            info.packageName == packageName &&
                info.name == LeitorAccessibilityService::class.java.name
        }
    }

    private fun getSelectionStatus(): String {
        val selecao = LeitorAccessibilityService.ultimaSelecao
            ?: return getString(LeitorAccessibilityService.statusCaptura)

        val posicao = when (selecao.metodoPosicao) {
            MetodoPosicao.COORDENADAS_CARACTERE -> getString(R.string.selection_position_exact)
            MetodoPosicao.ESTIMATIVA_ALTURA_BLOCO ->
                getString(R.string.selection_position_line_estimate)
            MetodoPosicao.INICIO_BLOCO -> getString(R.string.selection_position_block_start)
            MetodoPosicao.OCR -> getString(R.string.selection_position_ocr)
        }
        return getString(
            R.string.selection_result,
            selecao.texto.take(240),
            posicao,
        )
    }

    private fun abrirPermissaoSobreposicao() {
        if (Settings.canDrawOverlays(this)) return

        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        startActivity(intent)
    }

    private fun mostrarOuEsconderBolinha() {
        if (!Settings.canDrawOverlays(this)) {
            abrirPermissaoSobreposicao()
            return
        }

        val intent = Intent(this, LeitorBubbleService::class.java).apply {
            action = if (LeitorBubbleService.estaAtivo) {
                LeitorBubbleService.ACTION_HIDE
            } else {
                LeitorBubbleService.ACTION_SHOW
            }
        }

        startService(intent)
    }
}

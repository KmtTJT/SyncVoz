package com.exemplo.leitordevoz

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout

class LeitorBubbleService : Service() {
    companion object {
        const val ACTION_SHOW = "com.exemplo.leitordevoz.ACTION_SHOW_BUBBLE"
        const val ACTION_HIDE = "com.exemplo.leitordevoz.ACTION_HIDE_BUBBLE"
        const val ACTION_SUSPEND = "com.exemplo.leitordevoz.ACTION_SUSPEND_BUBBLE"
        const val ACTION_RESUME = "com.exemplo.leitordevoz.ACTION_RESUME_BUBBLE"

        private const val BUBBLE_SIZE_DP = 34
        private const val BUTTON_SIZE_DP = 38
        private const val BUTTON_GAP_DP = 6
        private const val EXPANDED_WIDTH_DP = BUBBLE_SIZE_DP + 2 * BUTTON_SIZE_DP + 2 * BUTTON_GAP_DP

        @Volatile
        var estaAtivo = false
            private set
    }

    private lateinit var windowManager: WindowManager
    private lateinit var container: LinearLayout
    private lateinit var bubble: View
    private lateinit var microphoneButton: ImageView
    private lateinit var speakerButton: ImageView
    private var parameters: WindowManager.LayoutParams? = null
    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var moveuBolinha = false
    private var expanded = false
    private var suspended = false
    private var wasExpandedBeforeSuspend = false
    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    private val estadoLeituraReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                LeitorAccessibilityService.ACTION_READING_STATE_CHANGED ->
                    atualizarIconeAltoFalante(
                        intent.getBooleanExtra(
                            LeitorAccessibilityService.EXTRA_READING_ACTIVE,
                            false,
                        ),
                    )
                LeitorAccessibilityService.ACTION_MICROPHONE_STATE_CHANGED ->
                    atualizarIconeMicrofone(
                        intent.getBooleanExtra(
                            LeitorAccessibilityService.EXTRA_MICROPHONE_ACTIVE,
                            false,
                        ),
                    )
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val filter = IntentFilter(LeitorAccessibilityService.ACTION_READING_STATE_CHANGED).apply {
            addAction(LeitorAccessibilityService.ACTION_MICROPHONE_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(estadoLeituraReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(estadoLeituraReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> esconderBolinha()
            ACTION_SUSPEND -> suspenderBolinha()
            ACTION_RESUME -> retomarBolinha()
            ACTION_SHOW -> {
                if (Settings.canDrawOverlays(this)) {
                    mostrarBolinha()
                } else {
                    stopSelf()
                }
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun mostrarBolinha() {
        if (parameters != null) return

        container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        microphoneButton = criarBotao(
            R.drawable.ic_microphone,
            R.string.bubble_microphone_description,
            onClick = {
                sendBroadcast(
                    Intent(LeitorAccessibilityService.ACTION_TOGGLE_MICROPHONE)
                        .setPackage(packageName),
                )
            },
        )
        speakerButton = criarBotao(
            R.drawable.ic_speaker,
            R.string.bubble_speaker_description,
            onClick = {
                if (LeitorAccessibilityService.estaLendo) {
                    solicitarParadaDaLeitura()
                } else if (LeitorAccessibilityService.estaConectado) {
                    sendBroadcast(
                        Intent(LeitorAccessibilityService.ACTION_START_SELECTION)
                            .setPackage(packageName),
                    )
                } else {
                    android.widget.Toast.makeText(
                        this,
                        R.string.accessibility_service_not_enabled,
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            },
        )
        atualizarIconeAltoFalante(LeitorAccessibilityService.estaLendo)
        atualizarIconeMicrofone(LeitorAccessibilityService.microfoneAtivo)
        bubble = View(this).apply {
            setBackgroundResource(R.drawable.bubble_background)
            alpha = 0.58f
            contentDescription = getString(R.string.bubble_description)
            elevation = 4.dpToPx().toFloat()
            setOnTouchListener { _, event -> tratarToqueBolinha(event) }
        }

        container.addView(microphoneButton, botaoLayoutParams())
        container.addView(speakerButton, botaoLayoutParams())
        container.addView(
            bubble,
            LinearLayout.LayoutParams(BUBBLE_SIZE_DP.dpToPx(), BUBBLE_SIZE_DP.dpToPx()),
        )
        atualizarExpansao(false, atualizarLargura = false)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        parameters = WindowManager.LayoutParams(
            BUBBLE_SIZE_DP.dpToPx(),
            BUBBLE_SIZE_DP.dpToPx(),
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 18
            y = 170
        }

        windowManager.addView(container, parameters)
        estaAtivo = true
    }

    private fun criarBotao(
        icon: Int,
        description: Int,
        onClick: () -> Unit = {},
    ): ImageView =
        ImageView(this).apply {
            setImageResource(icon)
            setBackgroundResource(R.drawable.bubble_button_background)
            contentDescription = getString(description)
            scaleType = ImageView.ScaleType.CENTER
            setPadding(9.dpToPx(), 9.dpToPx(), 9.dpToPx(), 9.dpToPx())
            elevation = 3.dpToPx().toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun atualizarIconeAltoFalante(estaLendo: Boolean) {
        if (!::speakerButton.isInitialized) return
        speakerButton.setImageResource(
            if (estaLendo) R.drawable.ic_stop else R.drawable.ic_speaker,
        )
        speakerButton.contentDescription = getString(
            if (estaLendo) R.string.bubble_stop_description
            else R.string.bubble_speaker_description,
        )
    }

    private fun atualizarIconeMicrofone(estaOuvindo: Boolean) {
        if (!::microphoneButton.isInitialized) return
        if (estaOuvindo) {
            microphoneButton.setColorFilter(Color.rgb(39, 130, 75))
            microphoneButton.contentDescription = getString(R.string.bubble_microphone_stop)
        } else {
            microphoneButton.clearColorFilter()
            microphoneButton.contentDescription =
                getString(R.string.bubble_microphone_description)
        }
    }

    private fun botaoLayoutParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(BUTTON_SIZE_DP.dpToPx(), BUTTON_SIZE_DP.dpToPx()).apply {
            marginEnd = BUTTON_GAP_DP.dpToPx()
        }

    private fun tratarToqueBolinha(event: MotionEvent): Boolean {
        val layout = parameters ?: return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                initialX = layout.x
                initialY = layout.y
                initialTouchX = event.rawX
                initialTouchY = event.rawY
                moveuBolinha = false
            }

            MotionEvent.ACTION_MOVE -> {
                val deltaX = (initialTouchX - event.rawX).toInt()
                val deltaY = (event.rawY - initialTouchY).toInt()
                if (Math.abs(deltaX) > touchSlop || Math.abs(deltaY) > touchSlop) {
                    moveuBolinha = true
                }
                layout.x = initialX + deltaX
                layout.y = initialY + deltaY
                windowManager.updateViewLayout(container, layout)
            }

            MotionEvent.ACTION_UP -> {
                if (!moveuBolinha) atualizarExpansao(!expanded)
            }

            MotionEvent.ACTION_CANCEL -> Unit
        }
        return true
    }

    private fun atualizarExpansao(abrir: Boolean, atualizarLargura: Boolean = true) {
        expanded = abrir
        microphoneButton.visibility = if (expanded) View.VISIBLE else View.GONE
        speakerButton.visibility = if (expanded) View.VISIBLE else View.GONE
        bubble.alpha = if (expanded) 1f else 0.58f

        if (atualizarLargura) {
            val layout = parameters ?: return
            layout.width = (if (expanded) EXPANDED_WIDTH_DP else BUBBLE_SIZE_DP).dpToPx()
            layout.height = (if (expanded) BUTTON_SIZE_DP else BUBBLE_SIZE_DP).dpToPx()
            windowManager.updateViewLayout(container, layout)
        }
    }

    private fun esconderBolinha() {
        if (::container.isInitialized && parameters != null) {
            windowManager.removeView(container)
        }
        parameters = null
        suspended = false
        estaAtivo = false
        stopSelf()
    }

    private fun suspenderBolinha() {
        if (parameters == null) return

        wasExpandedBeforeSuspend = expanded
        windowManager.removeView(container)
        parameters = null
        suspended = true
    }

    private fun retomarBolinha() {
        if (!suspended || !estaAtivo) return

        suspended = false
        mostrarBolinha()
        if (wasExpandedBeforeSuspend) atualizarExpansao(true)
        wasExpandedBeforeSuspend = false
    }

    private fun solicitarParadaDaLeitura() {
        sendBroadcast(
            Intent(LeitorAccessibilityService.ACTION_STOP_READING)
                .setPackage(packageName),
        )
    }

    override fun onDestroy() {
        unregisterReceiver(estadoLeituraReceiver)
        if (::container.isInitialized && parameters != null) {
            windowManager.removeView(container)
        }
        parameters = null
        suspended = false
        estaAtivo = false
        super.onDestroy()
    }

    private fun Int.dpToPx(): Int =
        (this * resources.displayMetrics.density).toInt()
}

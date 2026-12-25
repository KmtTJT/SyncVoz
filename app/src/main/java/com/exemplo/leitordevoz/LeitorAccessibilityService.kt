package com.exemplo.leitordevoz

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.text.Editable
import android.text.Spannable
import android.text.style.BackgroundColorSpan
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.text.BreakIterator
import java.text.Normalizer
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class MetodoPosicao {
    COORDENADAS_CARACTERE,
    ESTIMATIVA_ALTURA_BLOCO,
    INICIO_BLOCO,
    OCR,
}

data class PalavraReconhecida(
    val texto: String,
    val inicio: Int,
    val fim: Int,
    val limitesNaTela: Rect,
    val linha: Int = 0,
)

data class TextoSelecionado(
    val texto: String,
    val inicioDaFrase: Int,
    val metodoPosicao: MetodoPosicao,
    val limitesNaTela: Rect,
    val palavrasOcr: List<PalavraReconhecida> = emptyList(),
    val limitesCaracteres: List<Rect?> = emptyList(),
)

private data class PalavraOcrCandidata(
    val texto: String,
    val inicio: Int,
    val fim: Int,
    val linha: Int,
    val blocoOrigem: Int,
    val linhaOrigem: Int,
    val limitesNaCaptura: Rect,
    val limitesNaTela: Rect,
)

private data class LinhaOcrCandidata(
    val palavras: List<PalavraOcrCandidata>,
    val limitesNaCaptura: Rect,
    val limitesNaTela: Rect,
)

private data class TrechoFala(
    val texto: String,
    val inicioDaFrase: Int,
    val fimDaFrase: Int,
    val inicioNoTexto: Int,
)

private data class LimiteTexto(
    val inicio: Int,
    val fim: Int,
)

private data class TextoOcrCandidato(
    val texto: String,
    val palavras: List<PalavraOcrCandidata>,
    val limites: Rect,
    val limitesNaCaptura: Rect,
    val limitesDasLinhasNaCaptura: List<Rect>,
)

private data class MapeamentoCapturaOcr(
    val larguraImagem: Int,
    val alturaImagem: Int,
    val limitesTela: Rect,
) {
    fun paraTela(limites: Rect): Rect = Rect(
        limitesTela.left + (limites.left.toFloat() * limitesTela.width() / larguraImagem)
            .roundToInt(),
        limitesTela.top + (limites.top.toFloat() * limitesTela.height() / alturaImagem)
            .roundToInt(),
        limitesTela.left + (limites.right.toFloat() * limitesTela.width() / larguraImagem)
            .roundToInt(),
        limitesTela.top + (limites.bottom.toFloat() * limitesTela.height() / alturaImagem)
            .roundToInt(),
    )
}

class LeitorAccessibilityService : AccessibilityService() {
    companion object {
        const val ACTION_START_SELECTION = "com.exemplo.leitordevoz.ACTION_START_SELECTION"
        const val ACTION_STOP_READING = "com.exemplo.leitordevoz.ACTION_STOP_READING"
        const val ACTION_READING_STATE_CHANGED =
            "com.exemplo.leitordevoz.ACTION_READING_STATE_CHANGED"
        const val ACTION_TOGGLE_MICROPHONE =
            "com.exemplo.leitordevoz.ACTION_TOGGLE_MICROPHONE"
        const val ACTION_MICROPHONE_STATE_CHANGED =
            "com.exemplo.leitordevoz.ACTION_MICROPHONE_STATE_CHANGED"
        const val ACTION_MICROPHONE_PERMISSION_RESULT =
            "com.exemplo.leitordevoz.ACTION_MICROPHONE_PERMISSION_RESULT"
        const val ACTION_READ_TYPED_TEXT = "com.exemplo.leitordevoz.ACTION_READ_TYPED_TEXT"
        const val ACTION_SEND_TYPED_TEXT = "com.exemplo.leitordevoz.ACTION_SEND_TYPED_TEXT"
        const val ACTION_CLOSE_TEXT_PANEL = "com.exemplo.leitordevoz.ACTION_CLOSE_TEXT_PANEL"
        const val ACTION_ACCESSIBILITY_STOPPED =
            "com.exemplo.leitordevoz.ACTION_ACCESSIBILITY_STOPPED"
        const val EXTRA_READING_ACTIVE = "com.exemplo.leitordevoz.EXTRA_READING_ACTIVE"
        const val EXTRA_MICROPHONE_ACTIVE =
            "com.exemplo.leitordevoz.EXTRA_MICROPHONE_ACTIVE"
        const val EXTRA_MICROPHONE_PERMISSION_GRANTED =
            "com.exemplo.leitordevoz.EXTRA_MICROPHONE_PERMISSION_GRANTED"

        private const val OCR_GEOMETRY_LOG_TAG = "LeitorOCRGeometry"
        private const val OCR_MAX_DISTANCE_DP = 180
        private const val MAX_TREE_NODES = 2_000
        private const val SELECTION_TIMEOUT_MS = 20_000L
        private const val FEEDBACK_DURATION_MS = 5_000L
        private const val MICROPHONE_SILENCE_TIMEOUT_MS = 45_000L
        private const val RECOGNIZER_COMPLETE_SILENCE_MS = 8_000L
        private const val RECOGNIZER_POSSIBLE_SILENCE_MS = 4_000L
        private const val MICROPHONE_FINAL_RESULT_TIMEOUT_MS = 2_000L
        private const val MICROPHONE_RESTART_DELAY_MS = 350L
        private const val TEXT_PANEL_NORMAL_HEIGHT_RATIO = 0.40f
        private const val TEXT_PANEL_EXPANDED_HEIGHT_RATIO = 0.75f
        private val PADRAO_PALAVRA = Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)*")

        @Volatile
        var estaConectado = false
            private set

        @Volatile
        var estaLendo = false
            private set

        @Volatile
        var microfoneAtivo = false
            private set

        @Volatile
        var ultimaSelecao: TextoSelecionado? = null
            private set

        @Volatile
        var statusCaptura = R.string.selection_idle
            private set
    }

    private lateinit var windowManager: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { command -> mainHandler.post(command) }
    private var receiverRegistrado = false
    private var camadaSelecao: View? = null
    private var camadaFeedback: View? = null
    private var camadaDestaqueFrase: FrameLayout? = null
    private var camadaRetangulosFrase: FrameLayout? = null
    private var camadaDestaquePalavra: FrameLayout? = null
    private var timeoutSelecao: Runnable? = null
    private var timeoutFeedback: Runnable? = null
    private var bolinhaSuspensa = false
    private var textRecognizer: TextRecognizer? = null
    private var ocrRequestId = 0L
    private var phraseRenderRequestId = 0L
    private var wordRenderRequestId = 0L
    private var feedbackMetodo: String? = null
    private var feedbackCodigoErroCaptura: Int? = null
    private var selecaoLeituraAtual: TextoSelecionado? = null
    private var intervaloFraseAtual: IntRange? = null
    private var textoRoladoDuranteLeitura = false
    private var textToSpeech: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var microphonePanel: LinearLayout? = null
    private var microphonePanelLayoutParams: WindowManager.LayoutParams? = null
    private var microphonePanelExpandButton: ImageView? = null
    private var microphonePanelExpanded = false
    private var microphonePanelDesiredY = 0
    private var microphoneTargetFieldBounds: Rect? = null
    private var textInputMaximumHeight = 0
    private var textInput: EditText? = null
    private var textInputStatus: TextView? = null
    private var textInputMicrophoneButton: ImageView? = null
    private var microphoneListening = false
    private var microphoneSessionActive = false
    private var permissionRequestInProgress = false
    private var awaitingFinalSpeechResult = false
    private var updatingTextFromSpeech = false
    private var microphoneForegroundPackage: String? = null
    private var speechRecognitionGeneration = 0L
    private var speechSilenceTimeout: Runnable? = null
    private var speechFinalResultTimeout: Runnable? = null
    private var speechRestartRunnable: Runnable? = null
    private var lastSpeechActivityAt = 0L
    private var speechBaseText = ""
    private var lastPartialSpeechResult: String? = null
    private var textInputReader = false
    private var activeSpeechSegment: TrechoFala? = null
    private var phraseInputSpan: BackgroundColorSpan? = null
    private var wordInputSpan: BackgroundColorSpan? = null
    private var dragStartRawY = 0f
    private var dragStartWindowY = 0
    private var dragHandleMoved = false
    private val dragTouchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    private var ttsInicializado = false
    private var vozPtBrOfflineDisponivel = false
    private var erroTts = R.string.tts_engine_unavailable
    private var leituraAtual = 0L
    private var proximoUtterance = 0L
    private var utteranceAtivo: String? = null
    private var selecaoPendente: TextoSelecionado? = null
    private val frasesPendentes = ArrayDeque<TrechoFala>()

    private val pedidoSelecaoReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_START_SELECTION -> iniciarSelecao()
                ACTION_STOP_READING -> pararLeitura()
                ACTION_TOGGLE_MICROPHONE -> alternarMicrofone()
                ACTION_MICROPHONE_PERMISSION_RESULT -> receberResultadoPermissaoMicrofone(intent)
                ACTION_READ_TYPED_TEXT -> lerTextoDigitado()
                ACTION_SEND_TYPED_TEXT -> enviarTextoDigitado()
                ACTION_CLOSE_TEXT_PANEL -> fecharCaixaDeTexto()
            }
        }
    }

    private val progressoDaFala = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) = Unit

        override fun onDone(utteranceId: String) {
            mainHandler.post {
                if (!estaConectado || utteranceAtivo != utteranceId || !estaLendo) {
                    return@post
                }
                utteranceAtivo = null
                falarProximaFrase()
            }
        }

        override fun onRangeStart(
            utteranceId: String,
            start: Int,
            end: Int,
            frame: Int,
        ) {
            mainHandler.post {
                if (!estaConectado || utteranceAtivo != utteranceId ||
                    !estaLendo
                ) return@post
                val trecho = activeSpeechSegment ?: return@post
                if (textInputReader) {
                    destacarPalavraDigitada(trecho, start, end)
                } else if (!textoRoladoDuranteLeitura) {
                    destacarPalavraNaTela(trecho, start, end)
                }
            }
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onError(utteranceId: String) {
            falhaNaFala(utteranceId)
        }

        override fun onError(utteranceId: String, errorCode: Int) {
            falhaNaFala(utteranceId)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        if (!receiverRegistrado) {
            val filter = IntentFilter(ACTION_START_SELECTION).apply {
                addAction(ACTION_STOP_READING)
                addAction(ACTION_TOGGLE_MICROPHONE)
                addAction(ACTION_MICROPHONE_PERMISSION_RESULT)
                addAction(ACTION_READ_TYPED_TEXT)
                addAction(ACTION_SEND_TYPED_TEXT)
                addAction(ACTION_CLOSE_TEXT_PANEL)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(pedidoSelecaoReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(pedidoSelecaoReceiver, filter)
            }
            receiverRegistrado = true
        }

        estaConectado = true
        statusCaptura = R.string.selection_service_ready
        inicializarTextToSpeech()
    }

    private fun inicializarTextToSpeech() {
        if (textToSpeech != null) return

        ttsInicializado = false
        textToSpeech = TextToSpeech(this) { resultado ->
            mainHandler.post { configurarVoz(resultado) }
        }
    }

    private fun configurarVoz(resultado: Int) {
        if (!estaConectado) return
        val mecanismo = textToSpeech ?: return
        ttsInicializado = true

        if (resultado != TextToSpeech.SUCCESS) {
            erroTts = R.string.tts_engine_unavailable
            tratarVozIndisponivel()
            return
        }

        val voz = mecanismo.voices.orEmpty()
            .filter {
                it.locale.language.equals("pt", ignoreCase = true) &&
                    it.locale.country.equals("BR", ignoreCase = true) &&
                    !it.isNetworkConnectionRequired
            }
            .maxByOrNull { it.quality }

        if (voz == null || mecanismo.setVoice(voz) != TextToSpeech.SUCCESS) {
            erroTts = R.string.tts_offline_voice_unavailable
            tratarVozIndisponivel()
            return
        }

        mecanismo.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        mecanismo.setOnUtteranceProgressListener(progressoDaFala)
        vozPtBrOfflineDisponivel = true

        val selecao = selecaoPendente
        selecaoPendente = null
        if (selecao != null && estaLendo) prepararLeitura(selecao)
    }

    private fun tratarVozIndisponivel() {
        vozPtBrOfflineDisponivel = false
        if (selecaoPendente != null) {
            selecaoPendente = null
            pararLeitura()
            mostrarAvisoTts(erroTts)
        }
    }

    private fun iniciarLeitura(
        selecao: TextoSelecionado,
        noCampoDeTexto: Boolean = false,
    ) {
        pararLeitura()
        textInputReader = noCampoDeTexto

        if (!ttsInicializado) {
            selecaoPendente = selecao
            atualizarEstadoLeitura(true)
            return
        }

        if (!vozPtBrOfflineDisponivel) {
            textInputReader = false
            mostrarAvisoTts(erroTts)
            return
        }

        prepararLeitura(selecao)
    }

    private fun prepararLeitura(selecao: TextoSelecionado) {
        frasesPendentes.clear()
        selecaoLeituraAtual = selecao
        intervaloFraseAtual = null
        textoRoladoDuranteLeitura = false
        val inicio = selecao.inicioDaFrase.coerceIn(0, selecao.texto.length)
        val texto = selecao.texto.substring(inicio)
        val separador = BreakIterator.getSentenceInstance(Locale.forLanguageTag("pt-BR"))
        separador.setText(texto)

        var inicioFrase = separador.first()
        while (true) {
            val fimFrase = separador.next()
            if (fimFrase == BreakIterator.DONE) break
            adicionarFraseEmPartes(
                texto.substring(inicioFrase, fimFrase),
                inicio + inicioFrase,
            )
            inicioFrase = fimFrase
        }
        if (frasesPendentes.isEmpty() && texto.isNotBlank()) {
            adicionarFraseEmPartes(texto, inicio)
        }
        if (frasesPendentes.isEmpty()) {
            atualizarEstadoLeitura(false)
            return
        }
        if (BuildConfig.DEBUG) {
            Log.d("LeitorLeitura", "speechSegments=${frasesPendentes.size}")
            frasesPendentes.forEachIndexed { indice, trecho ->
                Log.d(
                    "LeitorLeitura",
                    "segment[$indice] range=${trecho.inicioDaFrase}..${trecho.fimDaFrase} " +
                        "text=\"${trecho.texto.logSeguro()}\"",
                )
            }
        }

        leituraAtual++
        atualizarEstadoLeitura(true)
        falarProximaFrase()
    }

    private fun adicionarFraseEmPartes(fraseOriginal: String, inicioOriginal: Int) {
        val primeiroCaracter = fraseOriginal.indexOfFirst { !it.isWhitespace() }
        if (primeiroCaracter < 0) return
        val depoisDoUltimoCaracter = fraseOriginal.indexOfLast { !it.isWhitespace() } + 1
        val frase = fraseOriginal.substring(primeiroCaracter, depoisDoUltimoCaracter)
        val inicioFraseAbsoluto = inicioOriginal + primeiroCaracter
        val fimFraseAbsoluto = inicioOriginal + depoisDoUltimoCaracter
        if (frase.isEmpty()) return

        val limite = TextToSpeech.getMaxSpeechInputLength().coerceAtLeast(1)
        var inicio = 0
        while (inicio < frase.length) {
            var fim = minOf(inicio + limite, frase.length)
            if (fim < frase.length) {
                while (fim > inicio && !frase[fim - 1].isWhitespace()) fim--
                if (fim == inicio) fim = minOf(inicio + limite, frase.length)
            }
            val trechoOriginal = frase.substring(inicio, fim)
            val inicioTrecho = trechoOriginal.indexOfFirst { !it.isWhitespace() }
            val fimTrecho = trechoOriginal.indexOfLast { !it.isWhitespace() } + 1
            if (inicioTrecho >= 0) {
                frasesPendentes.addLast(
                    TrechoFala(
                        texto = trechoOriginal.substring(inicioTrecho, fimTrecho),
                        inicioDaFrase = inicioFraseAbsoluto,
                        fimDaFrase = fimFraseAbsoluto,
                        inicioNoTexto = inicioFraseAbsoluto + inicio + inicioTrecho,
                    ),
                )
            }
            inicio = fim
            while (inicio < frase.length && frase[inicio].isWhitespace()) inicio++
        }
    }

    private fun falarProximaFrase() {
        if (!estaLendo) return

        if (frasesPendentes.isEmpty()) {
            utteranceAtivo = null
            atualizarEstadoLeitura(false)
            return
        }

        val mecanismo = textToSpeech ?: return
        val trecho = frasesPendentes.removeFirst()
        activeSpeechSegment = trecho
        val intervalo = trecho.inicioDaFrase until trecho.fimDaFrase
        if (intervaloFraseAtual != intervalo) {
            intervaloFraseAtual = intervalo
            if (textInputReader) {
                destacarFraseDigitada(trecho)
            } else if (textoRoladoDuranteLeitura) {
                mostrarDestaqueFrase(emptyList())
            } else {
                atualizarDestaqueFrase()
            }
        }
        val id = "leitura-${leituraAtual}-${proximoUtterance++}"
        utteranceAtivo = id
        val resultado = mecanismo.speak(
            trecho.texto,
            TextToSpeech.QUEUE_FLUSH,
            Bundle(),
            id,
        )
        if (resultado == TextToSpeech.ERROR) falhaNaFala(id)
    }

    private fun falhaNaFala(utteranceId: String) {
        mainHandler.post {
            if (!estaConectado || utteranceAtivo != utteranceId) return@post
            mostrarAvisoTts(R.string.tts_playback_error)
            pararLeitura()
        }
    }

    private fun pararLeitura() {
        val haviaLeitura = estaLendo || selecaoPendente != null || frasesPendentes.isNotEmpty()
        if (!haviaLeitura) {
            textInputReader = false
            activeSpeechSegment = null
            limparDestaqueFrase()
            limparDestaquesDaCaixa()
            return
        }

        leituraAtual++
        utteranceAtivo = null
        selecaoPendente = null
        frasesPendentes.clear()
        activeSpeechSegment = null
        atualizarEstadoLeitura(false)
        textToSpeech?.stop()
        textInputReader = false
        limparDestaquesDaCaixa()
    }

    private fun atualizarEstadoLeitura(ativa: Boolean) {
        if (estaLendo == ativa) return
        estaLendo = ativa
        if (!ativa) {
            limparDestaqueFrase()
            textInputReader = false
            activeSpeechSegment = null
            limparDestaquesDaCaixa()
        }
        sendBroadcast(
            Intent(ACTION_READING_STATE_CHANGED)
                .setPackage(packageName)
                .putExtra(EXTRA_READING_ACTIVE, ativa),
        )
    }

    private fun mostrarAvisoTts(mensagem: Int) {
        Toast.makeText(this, mensagem, Toast.LENGTH_LONG).show()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (!estaLendo) return
                textoRoladoDuranteLeitura = true
                mostrarDestaqueFrase(emptyList())
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            -> pararMicrofoneAoTrocarAplicativo(pacoteDaJanelaAtiva())
        }
    }

    private fun alternarMicrofone() {
        if (microphoneSessionActive) {
            pararSessaoDeDitado(aguardarResultadoFinal = true)
            return
        }
        if (!estaConectado) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(
                this,
                R.string.microphone_recognition_unavailable,
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            if (permissionRequestInProgress) return
            permissionRequestInProgress = true
            startActivity(
                Intent(this, MicrophonePermissionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            return
        }
        abrirCaixaDeTexto()
        iniciarSessaoDeDitado()
    }

    private fun iniciarSessaoDeDitado() {
        if (!estaConectado || microphoneSessionActive) return
        microphoneSessionActive = true
        lastSpeechActivityAt = SystemClock.elapsedRealtime()
        atualizarEstadoVisualMicrofone(estaOuvindo = true)
        agendarLimiteDeSilencio()
        iniciarReconhecimento()
    }

    private fun receberResultadoPermissaoMicrofone(intent: Intent) {
        permissionRequestInProgress = false
        if (!estaConectado) return
        val concedida = intent.getBooleanExtra(EXTRA_MICROPHONE_PERMISSION_GRANTED, false)
        if (!concedida) {
            Toast.makeText(this, R.string.microphone_permission_denied, Toast.LENGTH_LONG).show()
            return
        }
        abrirCaixaDeTexto()
        iniciarSessaoDeDitado()
    }

    private fun abrirCaixaDeTexto() {
        if (microphonePanel != null) return

        val painel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12.dpToPx(), 10.dpToPx(), 12.dpToPx(), 10.dpToPx())
            background = GradientDrawable().apply {
                setColor(Color.rgb(244, 250, 245))
                cornerRadius = 18.dpToPx().toFloat()
            }
            elevation = 8.dpToPx().toFloat()
        }
        val cabecalho = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titulo = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 13f
            setTextColor(Color.rgb(39, 69, 51))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val alcaDeArrasto = FrameLayout(this).apply {
            contentDescription = getString(R.string.text_input_drag_handle)
            isClickable = true
            setOnTouchListener { _, event -> arrastarCaixaDeTexto(event) }
        }
        val indicadorArrasto = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.rgb(155, 177, 160))
                cornerRadius = 3.dpToPx().toFloat()
            }
        }
        alcaDeArrasto.addView(
            indicadorArrasto,
            FrameLayout.LayoutParams(36.dpToPx(), 5.dpToPx(), Gravity.CENTER),
        )
        val fechar = TextView(this).apply {
            text = "×"
            textSize = 25f
            gravity = Gravity.CENTER
            contentDescription = getString(R.string.text_input_close)
            setTextColor(Color.rgb(39, 69, 51))
            isClickable = true
            isFocusable = true
            setPadding(10.dpToPx(), 0, 4.dpToPx(), 4.dpToPx())
            setOnClickListener { fecharCaixaDeTexto() }
        }
        cabecalho.addView(titulo)
        val botaoAmpliar = criarBotaoExpandirCaixa()
        cabecalho.addView(
            botaoAmpliar,
            LinearLayout.LayoutParams(36.dpToPx(), 36.dpToPx()).apply {
                marginEnd = 2.dpToPx()
            },
        )
        cabecalho.addView(
            alcaDeArrasto,
            LinearLayout.LayoutParams(52.dpToPx(), 36.dpToPx()),
        )
        cabecalho.addView(fechar)
        painel.addView(cabecalho)

        val linha = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val campo = EditText(this).apply {
            hint = getString(R.string.text_input_hint)
            textSize = 16f
            minLines = 1
            maxLines = Int.MAX_VALUE
            minHeight = 40.dpToPx()
            gravity = Gravity.TOP
            isVerticalScrollBarEnabled = true
            setTextColor(Color.rgb(35, 45, 38))
            setHintTextColor(Color.rgb(112, 126, 116))
            setBackgroundColor(Color.TRANSPARENT)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val controles = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val botaoMicrofone = criarBotaoCaixa(
            R.drawable.ic_microphone,
            R.string.bubble_microphone_description,
        ) { alternarMicrofone() }
        val botaoOuvir = criarBotaoCaixa(
            R.drawable.ic_speaker,
            R.string.text_input_read,
        ) { lerTextoDigitado() }
        val botaoEnviar = criarBotaoCaixa(
            R.drawable.ic_send,
            R.string.text_input_send,
        ) { enviarTextoDigitado() }
        controles.addView(botaoMicrofone, botaoCaixaLayoutParams())
        controles.addView(botaoOuvir, botaoCaixaLayoutParams())
        controles.addView(botaoEnviar, botaoCaixaLayoutParams())
        linha.addView(campo)
        linha.addView(controles)
        painel.addView(linha)

        val estado = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(68, 96, 75))
            setPadding(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 0)
        }
        painel.addView(estado)

        val larguraMaxima = (tamanhoDisplayReal().x - 24.dpToPx()).coerceAtLeast(1)
        @Suppress("DEPRECATION")
        val parametros = WindowManager.LayoutParams(
            minOf(300.dpToPx(), larguraMaxima),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 80.dpToPx()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
        microphoneTargetFieldBounds = limitesCampoFocadoAntesDaCaixa()
        windowManager.addView(painel, parametros)
        painel.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            atualizarAlturaMaximaDaCaixa(view, campo)
            ajustarPosicaoVerticalDaCaixa(view)
        }
        painel.viewTreeObserver.addOnGlobalLayoutListener {
            atualizarAlturaMaximaDaCaixa(painel, campo)
            ajustarPosicaoVerticalDaCaixa(painel)
        }
        microphonePanel = painel
        microphonePanelLayoutParams = parametros
        microphonePanelExpandButton = botaoAmpliar
        microphonePanelExpanded = false
        microphonePanelDesiredY = parametros.y
        textInputMaximumHeight = 0
        textInput = campo
        textInputStatus = estado
        textInputMicrophoneButton = botaoMicrofone
        atualizarAlturaMaximaDaCaixa(painel, campo)
        campo.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) =
                Unit

            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) =
                Unit

            override fun afterTextChanged(text: Editable?) {
                if (updatingTextFromSpeech) return
                if (microphoneListening) reiniciarReconhecimentoAposEdicao()
                if (textInputReader && estaLendo) pararLeitura()
                limparDestaquesDaCaixa()
            }
        })
        atualizarEstadoVisualMicrofone(microphoneListening)
    }

    private fun criarBotaoCaixa(
        icone: Int,
        descricao: Int,
        aoTocar: () -> Unit,
    ): ImageView =
        ImageView(this).apply {
            setImageResource(icone)
            setBackgroundResource(R.drawable.bubble_button_background)
            contentDescription = getString(descricao)
            scaleType = ImageView.ScaleType.CENTER
            setPadding(10.dpToPx(), 10.dpToPx(), 10.dpToPx(), 10.dpToPx())
            isClickable = true
            isFocusable = true
            setOnClickListener { aoTocar() }
        }

    private fun criarBotaoExpandirCaixa(): ImageView =
        ImageView(this).apply {
            setImageResource(R.drawable.ic_expand_box)
            setBackgroundResource(R.drawable.bubble_button_background)
            contentDescription = getString(R.string.text_input_expand)
            scaleType = ImageView.ScaleType.CENTER
            setPadding(8.dpToPx(), 8.dpToPx(), 8.dpToPx(), 8.dpToPx())
            isClickable = true
            isFocusable = true
            setOnClickListener {
                microphonePanelExpanded = !microphonePanelExpanded
                setImageResource(
                    if (microphonePanelExpanded) R.drawable.ic_collapse_box
                    else R.drawable.ic_expand_box,
                )
                contentDescription = getString(
                    if (microphonePanelExpanded) R.string.text_input_collapse
                    else R.string.text_input_expand,
                )
                val painel = microphonePanel
                val campo = textInput
                if (painel != null && campo != null) {
                    atualizarAlturaMaximaDaCaixa(painel, campo)
                    ajustarPosicaoVerticalDaCaixa(painel)
                }
            }
        }

    private fun botaoCaixaLayoutParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(44.dpToPx(), 44.dpToPx()).apply {
            topMargin = 2.dpToPx()
            bottomMargin = 2.dpToPx()
            marginStart = 6.dpToPx()
        }

    private fun arrastarCaixaDeTexto(event: MotionEvent): Boolean {
        val painel = microphonePanel ?: return false
        val parametros = microphonePanelLayoutParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartRawY = event.rawY
                dragStartWindowY = microphonePanelDesiredY
                dragHandleMoved = false
            }
            MotionEvent.ACTION_MOVE -> {
                val deslocamento = (event.rawY - dragStartRawY).toInt()
                if (!dragHandleMoved && kotlin.math.abs(deslocamento) <= dragTouchSlop) {
                    return true
                }
                dragHandleMoved = true
                val margem = 16.dpToPx()
                val teclado = alturaTecladoVisivel(painel)
                val minimoY = teclado + margem
                val maximoY = (
                    tamanhoDisplayReal().y - teclado - painel.height - margem
                    ).coerceAtLeast(minimoY)
                microphonePanelDesiredY =
                    (dragStartWindowY - deslocamento).coerceIn(minimoY, maximoY)
                ajustarPosicaoVerticalDaCaixa(painel)
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL,
            -> dragHandleMoved = false
        }
        return true
    }

    private fun atualizarAlturaMaximaDaCaixa(painel: View, campo: EditText) {
        val margem = 16.dpToPx()
        val alturaTela = tamanhoDisplayReal().y
        val teclado = alturaTecladoVisivel(painel)
        val alturaDisponivel = (alturaTela - teclado - margem * 2).coerceAtLeast(0)
        val proporcao = if (microphonePanelExpanded) {
            TEXT_PANEL_EXPANDED_HEIGHT_RATIO
        } else {
            TEXT_PANEL_NORMAL_HEIGHT_RATIO
        }
        val limitesCampo = microphoneTargetFieldBounds
        val larguraPainel = painel.width.takeIf { it > 0 }
            ?: (painel.layoutParams?.width ?: 0)
        if (limitesCampo != null && larguraPainel > 0) {
            val esquerdaPainel = (tamanhoDisplayReal().x - larguraPainel) / 2
            val direitaPainel = esquerdaPainel + larguraPainel
            if (esquerdaPainel < limitesCampo.right && direitaPainel > limitesCampo.left) {
                val espacoAcima = (limitesCampo.top - margem).coerceAtLeast(0)
                val espacoAbaixo = (
                    alturaTela - teclado - limitesCampo.bottom - margem
                    ).coerceAtLeast(0)
                val espacoSemCampo = maxOf(espacoAcima, espacoAbaixo)
                if (espacoSemCampo > 0) {
                    val limiteSemCampo = minOf(
                        espacoSemCampo,
                        (alturaTela * proporcao).roundToInt(),
                    )
                    val limiteDisponivel = minOf(alturaDisponivel, limiteSemCampo)
                    val limitePainel = limiteDisponivel
                    val alturaEstrutura = if (painel.height > 0 && campo.height > 0) {
                        painel.height - campo.height
                    } else {
                        132.dpToPx()
                    }
                    val alturaMaximaCampo = (limitePainel - alturaEstrutura)
                        .coerceAtLeast(campo.minHeight)
                    if (alturaMaximaCampo != textInputMaximumHeight) {
                        textInputMaximumHeight = alturaMaximaCampo
                        campo.maxHeight = alturaMaximaCampo
                        campo.requestLayout()
                    }
                    return
                }
            }
        }
        val limitePainel = minOf(
            (alturaTela * proporcao).roundToInt(),
            alturaDisponivel,
        )
        val alturaEstrutura = if (painel.height > 0 && campo.height > 0) {
            painel.height - campo.height
        } else {
            132.dpToPx()
        }
        val alturaMaximaCampo = (limitePainel - alturaEstrutura)
            .coerceAtLeast(campo.minHeight)
        if (alturaMaximaCampo == textInputMaximumHeight) return
        textInputMaximumHeight = alturaMaximaCampo
        campo.maxHeight = alturaMaximaCampo
        campo.requestLayout()
    }

    private fun alturaTecladoVisivel(painel: View): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = painel.rootWindowInsets
            if (insets?.isVisible(WindowInsets.Type.ime()) == true) {
                return insets.getInsets(WindowInsets.Type.ime()).bottom
            }
        }
        val quadroVisivel = Rect()
        painel.getWindowVisibleDisplayFrame(quadroVisivel)
        val alturaTeclado = tamanhoDisplayReal().y - quadroVisivel.bottom
        return if (alturaTeclado > 120.dpToPx()) alturaTeclado else 0
    }

    private fun ajustarPosicaoVerticalDaCaixa(painel: View) {
        val parametros = microphonePanelLayoutParams ?: return
        val margem = 16.dpToPx()
        val teclado = alturaTecladoVisivel(painel)
        val alturaTela = tamanhoDisplayReal().y
        val minimoY = teclado + margem
        val maximoY = (
            alturaTela - teclado - painel.height - margem
            ).coerceAtLeast(minimoY)
        var posicaoAjustada = microphonePanelDesiredY.coerceIn(minimoY, maximoY)
        val limitesCampo = microphoneTargetFieldBounds
        val larguraPainel = painel.width.takeIf { it > 0 }
            ?: (painel.layoutParams?.width ?: 0)
        if (limitesCampo != null && larguraPainel > 0) {
            val esquerdaPainel = (tamanhoDisplayReal().x - larguraPainel) / 2
            val direitaPainel = esquerdaPainel + larguraPainel
            val sobrepoeNaHorizontal = esquerdaPainel < limitesCampo.right &&
                direitaPainel > limitesCampo.left
            if (sobrepoeNaHorizontal) {
                val limiteAcima = alturaTela - (limitesCampo.top - margem)
                val limiteAbaixo = alturaTela -
                    (limitesCampo.bottom + margem + painel.height)
                val posicoesSeguras = listOf(limiteAcima, limiteAbaixo)
                    .filter { it in minimoY..maximoY }
                if (posicoesSeguras.isNotEmpty()) {
                    posicaoAjustada = posicoesSeguras.minByOrNull {
                        kotlin.math.abs(it - microphonePanelDesiredY)
                    } ?: posicaoAjustada
                }
            }
        }
        if (posicaoAjustada == parametros.y) return
        parametros.y = posicaoAjustada
        windowManager.updateViewLayout(painel, parametros)
    }

    private fun limitesCampoFocadoAntesDaCaixa(): Rect? {
        val campo = localizarCampoDeEntradaFocado() ?: return null
        return try {
            Rect().also(campo::getBoundsInScreen).takeUnless { it.isEmpty }
        } finally {
            reciclarNo(campo)
        }
    }

    private fun iniciarReconhecimento() {
        if (!estaConectado || !microphoneSessionActive || microphoneListening) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pararSessaoDeDitado(aguardarResultadoFinal = false)
            Toast.makeText(this, R.string.microphone_permission_denied, Toast.LENGTH_LONG).show()
            return
        }
        pararLeitura()

        val reconhecimento = try {
            SpeechRecognizer.createSpeechRecognizer(this)
        } catch (erro: RuntimeException) {
            encerrarSessaoDeDitado(cancelarReconhecimento = true)
            Toast.makeText(this, R.string.microphone_recognition_failed, Toast.LENGTH_LONG).show()
            return
        }
        val geracao = ++speechRecognitionGeneration
        speechRecognizer = reconhecimento
        speechBaseText = textInput?.text?.toString().orEmpty()
        lastPartialSpeechResult = null
        reconhecimento.setRecognitionListener(criarOuvinteDeReconhecimento(geracao))
        val pedido = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                RECOGNIZER_COMPLETE_SILENCE_MS,
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                RECOGNIZER_POSSIBLE_SILENCE_MS,
            )
        }
        try {
            microphoneForegroundPackage = pacoteDaJanelaAtiva()
            microphoneListening = true
            awaitingFinalSpeechResult = false
            reconhecimento.startListening(pedido)
        } catch (erro: SecurityException) {
            encerrarSessaoDeDitado(cancelarReconhecimento = true)
            Toast.makeText(this, R.string.microphone_permission_denied, Toast.LENGTH_LONG).show()
        } catch (erro: IllegalStateException) {
            encerrarSessaoDeDitado(cancelarReconhecimento = true)
            Toast.makeText(this, R.string.microphone_recognition_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun criarOuvinteDeReconhecimento(geracao: Long): RecognitionListener =
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = registrarAtividadeDeFala(geracao)
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                mainHandler.post {
                    if (geracao != speechRecognitionGeneration) return@post
                    Log.w(
                        "LeitorSpeech",
                        "recognitionError=$error (${nomeErroReconhecimento(error)})",
                    )
                    finalizarCicloDeReconhecimento(geracao, null, error)
                }
            }

            override fun onResults(results: Bundle?) {
                mainHandler.post {
                    if (geracao != speechRecognitionGeneration || !estaConectado) {
                        return@post
                    }
                    finalizarCicloDeReconhecimento(
                        geracao,
                        textoDosResultados(results),
                    )
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                mainHandler.post {
                    if (geracao != speechRecognitionGeneration ||
                        !microphoneSessionActive || !microphoneListening
                    ) {
                        return@post
                    }
                    val reconhecido = textoDosResultados(partialResults)
                    if (!reconhecido.isNullOrBlank()) {
                        lastPartialSpeechResult = reconhecido
                        aplicarResultadoDitado(speechBaseText, reconhecido)
                        registrarAtividadeDeFala(geracao)
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }

    private fun textoDosResultados(resultados: Bundle?): String? =
        resultados?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun comporTextoDitado(textoBase: String, reconhecido: String): String {
        if (textoBase.isEmpty()) return reconhecido
        if (reconhecido.isEmpty()) return textoBase
        val separador = if (textoBase.last().isWhitespace() || reconhecido.first().isWhitespace()) {
            ""
        } else {
            " "
        }
        return textoBase + separador + reconhecido
    }

    private fun aplicarResultadoDitado(textoBase: String, reconhecido: String) {
        val campo = textInput ?: return
        limparDestaquesDaCaixa()
        updatingTextFromSpeech = true
        try {
            campo.setText(comporTextoDitado(textoBase, reconhecido))
            campo.setSelection(campo.text.length)
            rolarCampoParaIndice(campo.text.length)
        } finally {
            updatingTextFromSpeech = false
        }
    }

    private fun registrarAtividadeDeFala(geracao: Long) {
        mainHandler.post {
            if (geracao != speechRecognitionGeneration || !microphoneSessionActive) return@post
            lastSpeechActivityAt = SystemClock.elapsedRealtime()
            agendarLimiteDeSilencio()
        }
    }

    private fun agendarLimiteDeSilencio() {
        speechSilenceTimeout?.let(mainHandler::removeCallbacks)
        val tempoSemFala = SystemClock.elapsedRealtime() - lastSpeechActivityAt
        val tempoRestante = (MICROPHONE_SILENCE_TIMEOUT_MS - tempoSemFala).coerceAtLeast(0L)
        speechSilenceTimeout = Runnable {
            if (!microphoneSessionActive) return@Runnable
            val restante = MICROPHONE_SILENCE_TIMEOUT_MS -
                (SystemClock.elapsedRealtime() - lastSpeechActivityAt)
            if (restante > 0) {
                agendarLimiteDeSilencio()
            } else {
                pararSessaoDeDitado(aguardarResultadoFinal = true)
            }
        }.also { mainHandler.postDelayed(it, tempoRestante) }
    }

    private fun finalizarCicloDeReconhecimento(
        geracao: Long,
        resultadoFinal: String?,
        codigoErro: Int? = null,
    ) {
        if (geracao != speechRecognitionGeneration) return
        val parcial = lastPartialSpeechResult
        val resultado = when {
            resultadoFinal.isNullOrBlank() -> parcial
            parcial != null && parcial.length > resultadoFinal.length -> parcial
            else -> resultadoFinal
        }
        if (!resultado.isNullOrBlank()) aplicarResultadoDitado(speechBaseText, resultado)

        destruirReconhecedorAtual()
        if (codigoErro == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            pararSessaoDeDitado(aguardarResultadoFinal = false)
            Toast.makeText(this, R.string.microphone_permission_denied, Toast.LENGTH_LONG).show()
        } else if (microphoneSessionActive) {
            agendarReinicioDoReconhecimento()
        }
    }

    private fun destruirReconhecedorAtual() {
        speechFinalResultTimeout?.let(mainHandler::removeCallbacks)
        speechFinalResultTimeout = null
        microphoneListening = false
        microphoneForegroundPackage = null
        awaitingFinalSpeechResult = false
        speechRecognizer?.destroy()
        speechRecognizer = null
        speechRecognitionGeneration++
    }

    private fun agendarReinicioDoReconhecimento() {
        speechRestartRunnable?.let(mainHandler::removeCallbacks)
        val geracao = speechRecognitionGeneration
        speechRestartRunnable = Runnable {
            if (estaConectado && microphoneSessionActive &&
                geracao == speechRecognitionGeneration
            ) {
                iniciarReconhecimento()
            }
        }.also { mainHandler.postDelayed(it, MICROPHONE_RESTART_DELAY_MS) }
    }

    private fun reiniciarReconhecimentoAposEdicao() {
        if (!microphoneSessionActive) return
        speechRestartRunnable?.let(mainHandler::removeCallbacks)
        speechRestartRunnable = null
        speechBaseText = textInput?.text?.toString().orEmpty()
        lastPartialSpeechResult = null
        speechRecognizer?.cancel()
        destruirReconhecedorAtual()
        agendarReinicioDoReconhecimento()
    }

    private fun pararSessaoDeDitado(aguardarResultadoFinal: Boolean) {
        if (!microphoneSessionActive && speechRecognizer == null) return
        microphoneSessionActive = false
        speechRestartRunnable?.let(mainHandler::removeCallbacks)
        speechRestartRunnable = null
        speechSilenceTimeout?.let(mainHandler::removeCallbacks)
        speechSilenceTimeout = null
        atualizarEstadoVisualMicrofone(estaOuvindo = false)
        val reconhecimento = speechRecognizer
        if (reconhecimento == null) {
            lastPartialSpeechResult?.let { aplicarResultadoDitado(speechBaseText, it) }
            return
        }
        if (!aguardarResultadoFinal) {
            lastPartialSpeechResult?.let { aplicarResultadoDitado(speechBaseText, it) }
            reconhecimento.cancel()
            destruirReconhecedorAtual()
            return
        }

        awaitingFinalSpeechResult = true
        try {
            reconhecimento.stopListening()
        } catch (erro: IllegalStateException) {
            lastPartialSpeechResult?.let { aplicarResultadoDitado(speechBaseText, it) }
            reconhecimento.cancel()
            destruirReconhecedorAtual()
            return
        }
        val geracao = speechRecognitionGeneration
        speechFinalResultTimeout?.let(mainHandler::removeCallbacks)
        speechFinalResultTimeout = Runnable {
            if (geracao != speechRecognitionGeneration) return@Runnable
            lastPartialSpeechResult?.let { aplicarResultadoDitado(speechBaseText, it) }
            reconhecimento.cancel()
            destruirReconhecedorAtual()
        }.also { mainHandler.postDelayed(it, MICROPHONE_FINAL_RESULT_TIMEOUT_MS) }
    }

    private fun encerrarSessaoDeDitado(cancelarReconhecimento: Boolean) {
        microphoneSessionActive = false
        speechRestartRunnable?.let(mainHandler::removeCallbacks)
        speechRestartRunnable = null
        speechSilenceTimeout?.let(mainHandler::removeCallbacks)
        speechSilenceTimeout = null
        atualizarEstadoVisualMicrofone(estaOuvindo = false)
        lastPartialSpeechResult?.let { aplicarResultadoDitado(speechBaseText, it) }
        if (cancelarReconhecimento) speechRecognizer?.cancel()
        destruirReconhecedorAtual()
    }

    private fun enviarTextoDigitado() {
        val textoNovo = textInput?.text?.toString()?.trim().orEmpty()
        if (textoNovo.isEmpty()) {
            Toast.makeText(this, R.string.text_input_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val campo = localizarCampoDeEntradaFocado()
        if (campo == null) {
            Toast.makeText(this, R.string.text_input_no_focused_field, Toast.LENGTH_LONG).show()
            return
        }

        try {
            if (campo.isPassword || campo.temTipoDeSenha()) {
                Toast.makeText(this, R.string.text_input_password_blocked, Toast.LENGTH_LONG).show()
                return
            }
            if (!campo.isEditable) {
                Toast.makeText(this, R.string.text_input_field_not_editable, Toast.LENGTH_LONG).show()
                return
            }
            val textoDoNo = campo.text?.toString().orEmpty()
            val dicaDoNo = campo.hintText?.toString()
            val textoIgualADica = !dicaDoNo.isNullOrEmpty() && textoDoNo == dicaDoNo
            val indicandoDica = campo.isShowingHintText
            val mostrandoDica = indicandoDica &&
                (dicaDoNo.isNullOrEmpty() || textoIgualADica)
            if (BuildConfig.DEBUG) {
                Log.d(
                    "LeitorDitado",
                    "sendField package=${campo.packageName} class=${campo.className} " +
                        "showingHint=$indicandoDica hintPresent=${!dicaDoNo.isNullOrEmpty()} " +
                        "textMatchesHint=$textoIgualADica textLength=${textoDoNo.length} " +
                        "usingEmpty=${mostrandoDica}",
                )
            }
            val textoAnterior = if (mostrandoDica) "" else textoDoNo
            val textoComAcrescimo = comporTextoDitado(textoAnterior, textoNovo)
            val argumentos = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    textoComAcrescimo,
                )
            }
            if (!campo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, argumentos)) {
                Toast.makeText(this, R.string.text_input_insert_blocked, Toast.LENGTH_LONG).show()
                return
            }
            Toast.makeText(this, R.string.text_input_inserted, Toast.LENGTH_SHORT).show()
        } catch (erro: RuntimeException) {
            Log.w("LeitorDitado", "O app em primeiro plano recusou inserir o texto.", erro)
            Toast.makeText(this, R.string.text_input_insert_blocked, Toast.LENGTH_LONG).show()
        } finally {
            reciclarNo(campo)
        }
    }

    private fun localizarCampoDeEntradaFocado(): AccessibilityNodeInfo? {
        for (janela in windows.sortedByDescending { it.layer }) {
            try {
                if (janela.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val raiz = janela.root ?: continue
                try {
                    if (raiz.packageName?.toString() == packageName) continue
                    val focado = raiz.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: continue
                    if (focado.isFocused) return focado
                    reciclarNo(focado)
                } finally {
                    reciclarNo(raiz)
                }
            } finally {
                janela.recycle()
            }
        }
        return null
    }

    private fun AccessibilityNodeInfo.temTipoDeSenha(): Boolean {
        val variacao = inputType and android.text.InputType.TYPE_MASK_VARIATION
        return when (inputType and android.text.InputType.TYPE_MASK_CLASS) {
            android.text.InputType.TYPE_CLASS_TEXT ->
                variacao == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variacao == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                    variacao == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            android.text.InputType.TYPE_CLASS_NUMBER ->
                variacao == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun atualizarEstadoVisualMicrofone(estaOuvindo: Boolean) {
        microfoneAtivo = estaOuvindo || microphoneSessionActive
        textInputStatus?.text =
            if (microfoneAtivo) getString(R.string.microphone_listening) else ""
        textInputStatus?.visibility = if (microfoneAtivo) View.VISIBLE else View.GONE
        if (microfoneAtivo) {
            textInputMicrophoneButton?.setColorFilter(Color.rgb(39, 130, 75))
            textInputMicrophoneButton?.contentDescription =
                getString(R.string.bubble_microphone_stop)
        } else {
            textInputMicrophoneButton?.clearColorFilter()
            textInputMicrophoneButton?.contentDescription =
                getString(R.string.bubble_microphone_description)
        }
        sendBroadcast(
            Intent(ACTION_MICROPHONE_STATE_CHANGED)
                .setPackage(packageName)
                .putExtra(EXTRA_MICROPHONE_ACTIVE, microfoneAtivo),
        )
    }

    private fun pararMicrofoneAoTrocarAplicativo(pacoteAtual: String?) {
        if (!microphoneSessionActive || pacoteAtual == null || pacoteAtual == packageName) return
        val pacoteOriginal = microphoneForegroundPackage ?: return
        if (pacoteAtual != pacoteOriginal) pararSessaoDeDitado(aguardarResultadoFinal = true)
    }

    private fun nomeErroReconhecimento(codigo: Int): String = when (codigo) {
        SpeechRecognizer.ERROR_AUDIO -> "ERROR_AUDIO"
        SpeechRecognizer.ERROR_CLIENT -> "ERROR_CLIENT"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "ERROR_INSUFFICIENT_PERMISSIONS"
        SpeechRecognizer.ERROR_NETWORK -> "ERROR_NETWORK"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ERROR_NETWORK_TIMEOUT"
        SpeechRecognizer.ERROR_NO_MATCH -> "ERROR_NO_MATCH"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ERROR_RECOGNIZER_BUSY"
        SpeechRecognizer.ERROR_SERVER -> "ERROR_SERVER"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ERROR_SPEECH_TIMEOUT"
        else -> "ERROR_UNKNOWN"
    }

    private fun pacoteDaJanelaAtiva(): String? {
        for (janela in windows.sortedByDescending { it.layer }) {
            try {
                if (janela.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val raiz = janela.root ?: continue
                try {
                    raiz.packageName?.toString()?.let { return it }
                } finally {
                    reciclarNo(raiz)
                }
            } finally {
                janela.recycle()
            }
        }
        return null
    }

    private fun lerTextoDigitado() {
        val texto = textInput?.text?.toString()?.trim().orEmpty()
        if (texto.isEmpty()) {
            Toast.makeText(this, R.string.text_input_empty, Toast.LENGTH_SHORT).show()
            return
        }
        pararSessaoDeDitado(aguardarResultadoFinal = false)
        textInput?.scrollTo(0, 0)
        iniciarLeitura(
            TextoSelecionado(
                texto = texto,
                inicioDaFrase = 0,
                metodoPosicao = MetodoPosicao.INICIO_BLOCO,
                limitesNaTela = Rect(),
            ),
            noCampoDeTexto = true,
        )
    }

    private fun destacarFraseDigitada(trecho: TrechoFala) {
        atualizarDestaquesDaCaixa(
            inicioFrase = trecho.inicioDaFrase,
            fimFrase = trecho.fimDaFrase,
        )
    }

    private fun destacarPalavraDigitada(trecho: TrechoFala, inicio: Int, fim: Int) {
        val inicioPalavra = (trecho.inicioNoTexto + inicio).coerceIn(0, trecho.fimDaFrase)
        val fimPalavra = (trecho.inicioNoTexto + fim).coerceIn(inicioPalavra, trecho.fimDaFrase)
        rolarCampoParaIndice(inicioPalavra)
        atualizarDestaquesDaCaixa(
            inicioFrase = trecho.inicioDaFrase,
            fimFrase = trecho.fimDaFrase,
            inicioPalavra = inicioPalavra,
            fimPalavra = fimPalavra,
        )
    }

    private fun rolarCampoParaIndice(indice: Int) {
        val campo = textInput ?: return
        campo.post {
            if (textInput !== campo) return@post
            val indiceSeguro = indice.coerceIn(0, campo.text.length)
            campo.bringPointIntoView(indiceSeguro)
        }
    }

    private fun destacarPalavraNaTela(trecho: TrechoFala, inicio: Int, fim: Int) {
        val selecao = selecaoLeituraAtual ?: return
        val intervalo = intervaloDaPalavra(trecho, inicio, fim) ?: return
        mostrarDestaquePalavra(limitesDaPalavra(selecao, intervalo))
    }

    private fun intervaloDaPalavra(
        trecho: TrechoFala,
        inicio: Int,
        fim: Int,
    ): LimiteTexto? {
        val inicioSeguro = inicio.coerceIn(0, trecho.texto.length)
        val fimSeguro = fim.coerceIn(inicioSeguro, trecho.texto.length)
        val palavra = PADRAO_PALAVRA.findAll(trecho.texto).firstOrNull { resultado ->
            if (fimSeguro > inicioSeguro) {
                resultado.range.first < fimSeguro && resultado.range.last + 1 > inicioSeguro
            } else {
                inicioSeguro in resultado.range
            }
        } ?: return null
        return LimiteTexto(
            inicio = trecho.inicioNoTexto + palavra.range.first,
            fim = trecho.inicioNoTexto + palavra.range.last + 1,
        )
    }

    private fun limitesDaPalavra(
        selecao: TextoSelecionado,
        intervalo: LimiteTexto,
    ): List<Rect> {
        if (selecao.metodoPosicao == MetodoPosicao.OCR) {
            return selecao.palavrasOcr
                .filter { it.inicio < intervalo.fim && it.fim > intervalo.inicio }
                .map { Rect(it.limitesNaTela) }
                .filterNot { it.isEmpty }
        }

        if (intervalo.inicio < 0 || intervalo.fim > selecao.limitesCaracteres.size) {
            return emptyList()
        }
        val caracteres = selecao.limitesCaracteres
            .subList(intervalo.inicio, intervalo.fim)
        if (caracteres.isEmpty() || caracteres.any { it == null || it.isEmpty }) {
            return emptyList()
        }
        return agruparLimitesPorLinha(caracteres.filterNotNull())
    }

    private fun atualizarDestaquesDaCaixa(
        inicioFrase: Int,
        fimFrase: Int,
        inicioPalavra: Int? = null,
        fimPalavra: Int? = null,
    ) {
        val texto = textInput?.text ?: return
        limparDestaquesDaCaixa()
        val inicio = inicioFrase.coerceIn(0, texto.length)
        val fim = fimFrase.coerceIn(inicio, texto.length)
        if (fim > inicio) {
            phraseInputSpan = BackgroundColorSpan(Color.rgb(220, 241, 224))
                .also { texto.setSpan(it, inicio, fim, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }
        }
        val palavraInicio = inicioPalavra?.coerceIn(inicio, fim) ?: return
        val palavraFim = fimPalavra?.coerceIn(palavraInicio, fim) ?: return
        if (palavraFim > palavraInicio) {
            wordInputSpan = BackgroundColorSpan(Color.rgb(112, 218, 143))
                .also {
                    texto.setSpan(
                        it,
                        palavraInicio,
                        palavraFim,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
        }
    }

    private fun limparDestaquesDaCaixa() {
        val texto = textInput?.text
        phraseInputSpan?.let { texto?.removeSpan(it) }
        wordInputSpan?.let { texto?.removeSpan(it) }
        phraseInputSpan = null
        wordInputSpan = null
    }

    private fun fecharCaixaDeTexto() {
        pararSessaoDeDitado(aguardarResultadoFinal = false)
        if (textInputReader && estaLendo) pararLeitura()
        removerCaixaDeTexto()
    }

    private fun removerCaixaDeTexto() {
        limparDestaquesDaCaixa()
        val painel = microphonePanel
        microphonePanel = null
        microphonePanelLayoutParams = null
        textInput = null
        textInputStatus = null
        textInputMicrophoneButton = null
        if (painel != null) windowManager.removeView(painel)
    }

    override fun onInterrupt() {
        cancelarSelecao(R.string.selection_cancelled)
        pararLeitura()
        encerrarSessaoDeDitado(cancelarReconhecimento = true)
        removerCaixaDeTexto()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        desconectar()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        desconectar()
        super.onDestroy()
    }

    private fun desconectar() {
        if (!estaConectado && !receiverRegistrado && textToSpeech == null) return
        estaConectado = false
        sendBroadcast(
            Intent(ACTION_ACCESSIBILITY_STOPPED).setPackage(packageName),
        )
        ocrRequestId++
        encerrarSessaoDeDitado(cancelarReconhecimento = true)
        removerCaixaDeTexto()
        cancelarCamadaSelecao()
        cancelarCamadaFeedback()
        pararLeitura()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        textRecognizer?.close()
        textRecognizer = null
        ttsInicializado = false
        vozPtBrOfflineDisponivel = false
        if (receiverRegistrado) {
            unregisterReceiver(pedidoSelecaoReceiver)
            receiverRegistrado = false
        }
        permissionRequestInProgress = false
        bolinhaSuspensa = false
        stopService(Intent(this, LeitorBubbleService::class.java))
    }

    private fun iniciarSelecao() {
        if (camadaSelecao != null) return

        ocrRequestId++
        ultimaSelecao = null
        statusCaptura = R.string.selection_waiting

        val camada = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            setOnTouchListener { _, event -> capturarToque(event) }
        }
        camada.addView(criarInstrucao(), FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP,
        ))

        val parametros = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        windowManager.addView(camada, parametros)
        camadaSelecao = camada
        startService(
            Intent(this, LeitorBubbleService::class.java)
                .setAction(LeitorBubbleService.ACTION_SUSPEND),
        )
        bolinhaSuspensa = true

        timeoutSelecao = Runnable {
            cancelarSelecao(R.string.selection_timeout)
        }.also { mainHandler.postDelayed(it, SELECTION_TIMEOUT_MS) }
    }

    private fun criarInstrucao(): View {
        val faixa = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16.dpToPx(), 12.dpToPx(), 12.dpToPx(), 12.dpToPx())
            background = GradientDrawable().apply {
                setColor(Color.rgb(239, 247, 241))
                cornerRadius = 18.dpToPx().toFloat()
            }
            elevation = 8.dpToPx().toFloat()
        }

        val instrucao = TextView(this).apply {
            text = getString(R.string.selection_overlay_instruction)
            textSize = 14f
            setTextColor(Color.rgb(39, 69, 51))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val cancelar = TextView(this).apply {
            text = getString(R.string.selection_overlay_cancel)
            textSize = 14f
            setTextColor(Color.rgb(39, 69, 51))
            setPadding(12.dpToPx(), 8.dpToPx(), 8.dpToPx(), 8.dpToPx())
            isClickable = true
            isFocusable = true
            setOnClickListener { cancelarSelecao(R.string.selection_cancelled) }
        }
        faixa.addView(instrucao)
        faixa.addView(cancelar)

        return faixa
    }

    private fun capturarToque(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> selecionarTextoNoPonto(event.rawX.toInt(), event.rawY.toInt())
            MotionEvent.ACTION_CANCEL -> cancelarSelecao(R.string.selection_cancelled)
        }
        return true
    }

    private fun selecionarTextoNoPonto(x: Int, y: Int) {
        cancelarCamadaSelecao()
        val requestId = ++ocrRequestId
        ultimaSelecao = null
        val captura = localizarTexto(x, y)
        if (captura != null) {
            concluirSelecao(captura)
            retomarBolinha()
            return
        }

        statusCaptura = R.string.selection_ocr_processing
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            concluirFalhaOcr(requestId, R.string.selection_ocr_android_version)
            return
        }
        capturarTelaParaOcr(x, y, requestId)
    }

    private fun concluirSelecao(captura: TextoSelecionado) {
        ultimaSelecao = captura
        feedbackMetodo = when (captura.metodoPosicao) {
            MetodoPosicao.OCR -> getString(R.string.selection_method_ocr)
            else -> getString(R.string.selection_method_accessibility_tree)
        }
        feedbackCodigoErroCaptura = null
        statusCaptura = when (captura.metodoPosicao) {
            MetodoPosicao.COORDENADAS_CARACTERE -> R.string.selection_found_exact
            MetodoPosicao.ESTIMATIVA_ALTURA_BLOCO -> R.string.selection_found_line_estimate
            MetodoPosicao.INICIO_BLOCO -> R.string.selection_found_block_start
            MetodoPosicao.OCR -> R.string.selection_found_ocr
        }
        mostrarFeedback(captura)
        iniciarLeitura(captura)
    }

    private fun capturarTelaParaOcr(x: Int, y: Int, requestId: Long) {
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        if (!estaConectado || requestId != ocrRequestId) {
                            screenshot.hardwareBuffer.close()
                            return
                        }
                        processarCapturaOcr(screenshot, x, y, requestId)
                    }

                    override fun onFailure(errorCode: Int) {
                        val pacote = pacoteNoPonto(x, y)
                        Log.w(
                            "LeitorOCR",
                            "Screenshot indisponivel. codigo=$errorCode package=$pacote",
                        )
                        concluirFalhaOcr(
                            requestId,
                            R.string.selection_ocr_capture_blocked,
                            errorCode,
                        )
                    }
                },
            )
        } catch (erro: Exception) {
            Log.e("LeitorOCR", "Não foi possível solicitar a captura.", erro)
            concluirFalhaOcr(requestId, R.string.selection_ocr_capture_blocked)
        }
    }

    private fun processarCapturaOcr(
        screenshot: ScreenshotResult,
        x: Int,
        y: Int,
        requestId: Long,
    ) {
        if (!estaConectado || requestId != ocrRequestId) {
            screenshot.hardwareBuffer.close()
            return
        }
        val bitmap = try {
            bitmapDaCaptura(screenshot)
        } catch (erro: Exception) {
            Log.e("LeitorOCR", "Falha ao preparar captura em memória.", erro)
            concluirFalhaOcr(requestId, R.string.selection_ocr_capture_blocked)
            return
        }
        val tamanhoDisplay = tamanhoDisplayReal()
        val limitesDisplay = Rect(0, 0, tamanhoDisplay.x, tamanhoDisplay.y)
        val metricas = resources.displayMetrics
        val mapeamento = MapeamentoCapturaOcr(
            larguraImagem = bitmap.width,
            alturaImagem = bitmap.height,
            limitesTela = limitesDisplay,
        )
        if (BuildConfig.DEBUG) {
            Log.d(
                OCR_GEOMETRY_LOG_TAG,
                "screenshot=${bitmap.width}x${bitmap.height} " +
                    "displayReal=${tamanhoDisplay.x}x${tamanhoDisplay.y} " +
                    "displayMetrics=${metricas.widthPixels}x${metricas.heightPixels} " +
                    "windowBounds=${limitesDaTela()} touch=($x,$y)",
            )
        }

        val recognizer = textRecognizer ?: TextRecognition
            .getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .also { textRecognizer = it }
        try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener(mainExecutor) { resultado ->
                    try {
                        if (requestId != ocrRequestId) return@addOnSuccessListener
                        val selecao = selecionarBlocoOcr(resultado, x, y, mapeamento)
                        if (selecao == null) {
                            concluirFalhaOcr(requestId, R.string.selection_not_found)
                        } else {
                            concluirSelecao(selecao)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }

                .addOnFailureListener(mainExecutor) { erro ->
                    bitmap.recycle()
                    Log.e("LeitorOCR", "Falha no reconhecimento offline.", erro)
                    concluirFalhaOcr(requestId, R.string.selection_ocr_failed)
                }
        } catch (erro: Exception) {
            bitmap.recycle()
            Log.e("LeitorOCR", "Não foi possível processar a captura.", erro)
            concluirFalhaOcr(requestId, R.string.selection_ocr_failed)
        }
    }

    private fun bitmapDaCaptura(screenshot: ScreenshotResult): Bitmap {
        val buffer = screenshot.hardwareBuffer
        try {
            val colorSpace = screenshot.colorSpace
                ?: throw IllegalStateException("A captura não informou o espaço de cor.")
            val imagemHardware = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                ?: throw IllegalStateException("Não foi possível abrir a captura.")
            try {
                return imagemHardware.copy(Bitmap.Config.ARGB_8888, false)
                    ?: throw IllegalStateException("Não foi possível copiar a captura.")
            } finally {
                imagemHardware.recycle()
            }
        } finally {
            buffer.close()
        }
    }

    private fun selecionarBlocoOcr(
        resultado: Text,
        x: Int,
        y: Int,
        mapeamento: MapeamentoCapturaOcr,
    ): TextoSelecionado? {
        val linhas = extrairLinhasOcr(resultado, mapeamento)
        if (linhas.isEmpty()) return null
        val indiceTocado = linhas.indices
            .filterNot { linhaOcrIgnorada(textoDaLinha(linhas[it])) }
            .minByOrNull { distanciaAoPontoQuadrada(linhas[it].limitesNaTela, x, y) }
            ?: return null
        val distanciaMaxima = (OCR_MAX_DISTANCE_DP * resources.displayMetrics.density).toInt()
        if (distanciaAoPontoQuadrada(linhas[indiceTocado].limitesNaTela, x, y) >
            distanciaMaxima.toLong() * distanciaMaxima
        ) return null

        val intervaloComentario = encontrarIntervaloComentario(linhas, indiceTocado)
        val linhasComentario = linhas.subList(
            intervaloComentario.first,
            intervaloComentario.last + 1,
        )
        val maisProximo = criarCandidatoOcr(linhasComentario) ?: return null
        val palavraTocada = maisProximo.palavras.minByOrNull {
            distanciaAoPontoQuadrada(it.limitesNaTela, x, y)
        } ?: return null
        if (BuildConfig.DEBUG) {
            Log.d(
                OCR_GEOMETRY_LOG_TAG,
                "chosenRows=${intervaloComentario.first}..${intervaloComentario.last} " +
                    "captureBounds=${maisProximo.limitesNaCaptura} " +
                    "screenBounds=${maisProximo.limites} " +
                    "lineCount=${linhasComentario.size} wordCount=${maisProximo.palavras.size} " +
                    "selectedText=\"${maisProximo.texto.logSeguro()}\"",
            )
            linhas.forEachIndexed { index, linha ->
                val escolhida = index in intervaloComentario
                Log.d(
                    OCR_GEOMETRY_LOG_TAG,
                    "visualLine[$index] chosen=$escolhida " +
                        "sources=${linha.palavras.map { "${it.blocoOrigem}:${it.linhaOrigem}" }.distinct()} " +
                        "capture=${linha.limitesNaCaptura} text=\"${textoDaLinha(linha).logSeguro()}\"",
                )
            }
            maisProximo.palavras.forEachIndexed { index, palavra ->
                Log.d(
                    OCR_GEOMETRY_LOG_TAG,
                    "wordBox[$index] capture=${palavra.limitesNaCaptura} " +
                        "screen=${palavra.limitesNaTela}",
                )
            }
        }
        return TextoSelecionado(
            texto = maisProximo.texto,
            inicioDaFrase = inicioDaFrase(maisProximo.texto, palavraTocada.inicio),
            metodoPosicao = MetodoPosicao.OCR,
            limitesNaTela = maisProximo.limites,
            palavrasOcr = maisProximo.palavras.map {
                PalavraReconhecida(
                    texto = it.texto,
                    inicio = it.inicio,
                    fim = it.fim,
                    limitesNaTela = it.limitesNaTela,
                    linha = it.linha,
                )
            },
        )
    }

    private fun extrairLinhasOcr(
        resultado: Text,
        mapeamento: MapeamentoCapturaOcr,
    ): List<LinhaOcrCandidata> {
        val linhasOriginais = mutableListOf<LinhaOcrCandidata>()
        var ordemLinha = 0
        for ((indiceBloco, bloco) in resultado.textBlocks.withIndex()) {
            if (BuildConfig.DEBUG) {
                Log.d(
                    OCR_GEOMETRY_LOG_TAG,
                    "sourceBlock[$indiceBloco] order=$indiceBloco " +
                        "bounds=${bloco.boundingBox} text=\"${bloco.text.logSeguro()}\"",
                )
            }
            for ((indiceLinha, linha) in bloco.lines.withIndex()) {
                val palavras = linha.elements.mapNotNull { elemento ->
                    val palavra = elemento.text.trim()
                    val caixa = elemento.boundingBox ?: return@mapNotNull null
                    if (palavra.isEmpty() || caixa.isEmpty) return@mapNotNull null
                    PalavraOcrCandidata(
                        texto = palavra,
                        inicio = 0,
                        fim = 0,
                        linha = -1,
                        blocoOrigem = indiceBloco,
                        linhaOrigem = indiceLinha,
                        limitesNaCaptura = Rect(caixa),
                        limitesNaTela = mapeamento.paraTela(caixa),
                    )
                }.sortedBy { it.limitesNaCaptura.left }
                if (BuildConfig.DEBUG) {
                    Log.d(
                        OCR_GEOMETRY_LOG_TAG,
                        "sourceLine[$ordemLinha] block=$indiceBloco line=$indiceLinha " +
                            "bounds=${linha.boundingBox} text=\"${linha.text.logSeguro()}\"",
                    )
                }
                ordemLinha++
                if (palavras.isEmpty()) continue
                val limitesCaptura = unirLimites(palavras.map { it.limitesNaCaptura })
                val limitesTela = unirLimites(palavras.map { it.limitesNaTela })
                linhasOriginais += LinhaOcrCandidata(palavras, limitesCaptura, limitesTela)
            }
        }
        return fundirFragmentosDaMesmaLinha(linhasOriginais)
    }

    private fun fundirFragmentosDaMesmaLinha(
        linhas: List<LinhaOcrCandidata>,
    ): List<LinhaOcrCandidata> {
        val resultado = mutableListOf<LinhaOcrCandidata>()
        for (linha in linhas.sortedWith(
            compareBy<LinhaOcrCandidata> { it.limitesNaTela.top }
                .thenBy { it.limitesNaTela.left },
        )) {
            val anterior = resultado.lastOrNull()
            if (anterior == null) {
                resultado += linha
                continue
            }
            val mesmaAltura =
                kotlin.math.abs(anterior.limitesNaTela.centerY() - linha.limitesNaTela.centerY()) <=
                maxOf(
                    5.dpToPx().toFloat(),
                    minOf(anterior.limitesNaTela.height(), linha.limitesNaTela.height()) * 0.45f,
                )
            val distanciaHorizontal =
                maxOf(0, linha.limitesNaTela.left - anterior.limitesNaTela.right)
            val mesmaLinha = mesmaAltura && distanciaHorizontal <= maxOf(
                14.dpToPx().toFloat(),
                linha.limitesNaTela.height() * 1.7f,
            )
            if (!mesmaLinha) {
                resultado += linha
            } else {
                val palavras = (anterior.palavras + linha.palavras)
                    .sortedBy { it.limitesNaTela.left }
                resultado[resultado.lastIndex] = LinhaOcrCandidata(
                    palavras = palavras,
                    limitesNaCaptura = unirLimites(palavras.map { it.limitesNaCaptura }),
                    limitesNaTela = unirLimites(palavras.map { it.limitesNaTela }),
                )
            }
        }
        return resultado
    }

    private fun textoDaLinha(linha: LinhaOcrCandidata): String =
        linha.palavras.joinToString(" ") { it.texto }

    private fun encontrarIntervaloComentario(
        linhas: List<LinhaOcrCandidata>,
        indiceTocado: Int,
    ): IntRange {
        val alturaReferencia = linhas[indiceTocado].limitesNaTela.height()
        var primeiro = indiceTocado
        while (primeiro > 0) {
            val anterior = linhas[primeiro - 1]
            val atual = linhas[primeiro]
            if (linhaOcrIgnorada(textoDaLinha(anterior)) ||
                pareceNomeDeUsuario(anterior, alturaReferencia) ||
                !linhasDoMesmoParagrafo(anterior, atual)
            ) break
            primeiro--
        }

        var ultimo = indiceTocado
        while (ultimo < linhas.lastIndex) {
            val proxima = linhas[ultimo + 1]
            val atual = linhas[ultimo]
            if (linhaOcrIgnorada(textoDaLinha(proxima)) ||
                pareceNomeDeUsuario(proxima, alturaReferencia) ||
                !linhasDoMesmoParagrafo(atual, proxima)
            ) break
            ultimo++
        }
        return primeiro..ultimo
    }

    private fun linhasDoMesmoParagrafo(
        anterior: LinhaOcrCandidata,
        proxima: LinhaOcrCandidata,
    ): Boolean {
        val altura = minOf(anterior.limitesNaTela.height(), proxima.limitesNaTela.height())
        val margemAlinhamento = maxOf(12.dpToPx().toFloat(), altura * 0.7f)
        val distanciaMargem = kotlin.math.abs(
            anterior.limitesNaTela.left - proxima.limitesNaTela.left,
        )
        val espacoVertical = proxima.limitesNaTela.top - anterior.limitesNaTela.bottom
        val espacoMaximo = maxOf(8.dpToPx().toFloat(), altura * 0.9f)
        return distanciaMargem <= margemAlinhamento && espacoVertical <= espacoMaximo
    }

    private fun pareceNomeDeUsuario(linha: LinhaOcrCandidata, alturaReferencia: Int): Boolean {
        val texto = textoDaLinha(linha).trim()
        val quantidadePalavras = linha.palavras.size
        val semPontuacaoDeFrase = !texto.contains(Regex("[.!?,;:]"))
        return quantidadePalavras in 1..4 &&
            texto.length in 3..40 &&
            semPontuacaoDeFrase &&
            linha.limitesNaTela.height() < alturaReferencia * 0.65f
    }

    private fun criarCandidatoOcr(linhas: List<LinhaOcrCandidata>): TextoOcrCandidato? {
        val texto = StringBuilder()
        val palavras = mutableListOf<PalavraOcrCandidata>()
        val limitesDasLinhas = mutableListOf<Rect>()
        for ((indiceLinha, linha) in linhas.withIndex()) {
            if (texto.isNotEmpty()) texto.append(' ')
            val inicioLinha = texto.length
            for (palavraOriginal in linha.palavras.sortedBy { it.limitesNaTela.left }) {
                if (texto.length > inicioLinha) texto.append(' ')
                val inicio = texto.length
                texto.append(palavraOriginal.texto)
                palavras += palavraOriginal.copy(
                    inicio = inicio,
                    fim = texto.length,
                    linha = indiceLinha,
                )
            }
            limitesDasLinhas += Rect(linha.limitesNaCaptura)
        }
        if (texto.isEmpty() || palavras.isEmpty()) return null
        return TextoOcrCandidato(
            texto = texto.toString(),
            palavras = palavras,
            limites = unirLimites(linhas.map { it.limitesNaTela }),
            limitesNaCaptura = unirLimites(linhas.map { it.limitesNaCaptura }),
            limitesDasLinhasNaCaptura = limitesDasLinhas,
        )
    }

    private fun unirLimites(retangulos: List<Rect>): Rect {
        val limites = Rect()
        retangulos.filterNot { it.isEmpty }.forEach { retangulo ->
            if (limites.isEmpty) limites.set(retangulo) else limites.union(retangulo)
        }
        return limites
    }

    private fun String.logSeguro(): String =
        replace("\n", "\\n").replace("\r", "\\r").take(3_000)

    private fun linhaOcrIgnorada(texto: String): Boolean {
        val normalizada = Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(Locale.ROOT)
            .trim()
        if (normalizada.isEmpty()) return true
        val rotulosDeControle = setOf(
            "responder", "curtir", "gostei", "nao gostei", "compartilhar",
            "traduzir", "ver traducao", "ver original", "ler mais",
            "mostrar menos", "ver menos", "mais", "ver mais",
        )
        if (rotulosDeControle.any {
                normalizada == it || normalizada.startsWith("$it ")
            }
        ) return true
        return normalizada.matches(Regex("@\\S+")) ||
            normalizada.matches(Regex("\\d+")) ||
            normalizada.matches(Regex("\\d+(\\s+\\d+)?\\s*(mil|mi|curtidas?|likes?)")) ||
            normalizada.matches(
                Regex("((ha|hace|ago)\\s+)?\\d+\\s*(s|min|h|d|sem|semanas?|mes|meses|ano|anos|weeks?|days?)",
                ),
            )
    }

    private fun concluirFalhaOcr(requestId: Long, mensagem: Int, errorCode: Int? = null) {
        if (!estaConectado || requestId != ocrRequestId) return
        ultimaSelecao = null
        statusCaptura = mensagem
        feedbackMetodo = if (errorCode != null) {
            getString(R.string.selection_method_capture_error)
        } else {
            getString(R.string.selection_method_ocr)
        }
        feedbackCodigoErroCaptura = errorCode
        mostrarFeedback(null, mensagem)
        retomarBolinha()
    }

    private fun pacoteNoPonto(x: Int, y: Int): String {
        for (janela in windows) {
            try {
                val limites = Rect()
                janela.getBoundsInScreen(limites)
                if (!limites.contains(x, y)) continue
                val raiz = janela.root ?: continue
                try {
                    return raiz.packageName?.toString() ?: "desconhecido"
                } finally {
                    reciclarNo(raiz)
                }
            } finally {
                janela.recycle()
            }
        }
        return "desconhecido"
    }

    private fun localizarTexto(x: Int, y: Int): TextoSelecionado? {
        val janelas = windows.sortedByDescending { it.layer }
        for (janela in janelas) {
            try {
                val limitesJanela = Rect()
                janela.getBoundsInScreen(limitesJanela)
                val raiz = janela.root
                try {
                    val pacote = raiz?.packageName?.toString()
                    if (janela.type != AccessibilityWindowInfo.TYPE_APPLICATION ||
                        !limitesJanela.contains(x, y) ||
                        raiz == null ||
                        pacote == packageName
                    ) continue

                    val no = encontrarNoDeTexto(raiz, x, y) ?: continue
                    try {
                        return criarSelecao(no, x, y)
                    } finally {
                        reciclarNo(no)
                    }
                } finally {
                    raiz?.let(::reciclarNo)
                }
            } finally {
                janela.recycle()
            }
        }

        val raizAtiva = rootInActiveWindow ?: return null
        return try {
            val pacote = raizAtiva.packageName?.toString()
            if (pacote == packageName) return null
            val no = encontrarNoDeTexto(raizAtiva, x, y) ?: return null
            try {
                criarSelecao(no, x, y)
            } finally {
                reciclarNo(no)
            }
        } finally {
            reciclarNo(raizAtiva)
        }
    }

    private fun distanciaAoPontoQuadrada(limites: Rect, x: Int, y: Int): Long {
        if (limites.isEmpty) return Long.MAX_VALUE
        val distanciaX = when {
            x < limites.left -> limites.left - x
            x > limites.right -> x - limites.right
            else -> 0
        }.toLong()
        val distanciaY = when {
            y < limites.top -> limites.top - y
            y > limites.bottom -> y - limites.bottom
            else -> 0
        }.toLong()
        return distanciaX * distanciaX + distanciaY * distanciaY
    }

    private fun encontrarNoDeTexto(
        raiz: AccessibilityNodeInfo,
        x: Int,
        y: Int,
    ): AccessibilityNodeInfo? {
        var melhorNo: AccessibilityNodeInfo? = null
        var menorArea = Long.MAX_VALUE
        var maiorProfundidade = -1
        var visitados = 0

        fun visitar(no: AccessibilityNodeInfo, profundidade: Int) {
            if (profundidade > 40 || visitados >= MAX_TREE_NODES) return
            visitados++
            if (!no.isVisibleToUser) return
            val limites = Rect()
            no.getBoundsInScreen(limites)
            if (!limites.contains(x, y)) return

            val texto = no.text
            if (!texto.isNullOrBlank()) {
                val area = limites.width().toLong() * limites.height().toLong()
                if (area < menorArea || (area == menorArea && profundidade > maiorProfundidade)) {
                    melhorNo?.let(::reciclarNo)
                    melhorNo = AccessibilityNodeInfo(no)
                    menorArea = area
                    maiorProfundidade = profundidade
                }
            }

            for (indice in 0 until no.childCount) {
                if (visitados >= MAX_TREE_NODES) break
                val filho = no.getChild(indice) ?: continue
                try {
                    visitar(filho, profundidade + 1)
                } finally {
                    reciclarNo(filho)
                }
            }
        }

        visitar(raiz, 0)
        return melhorNo
    }

    private fun criarSelecao(no: AccessibilityNodeInfo, x: Int, y: Int): TextoSelecionado? {
        val texto = no.text?.toString()?.takeIf { it.isNotBlank() } ?: return null
        val limites = Rect()
        no.getBoundsInScreen(limites)
        val limitesCaracteres = obterPosicoesCaracteres(no, texto)
        val indiceExato = encontrarCaractereMaisProximo(limitesCaracteres, x, y)
        val indiceEstimado = if (indiceExato == null) {
            estimarCaracterePelaAltura(texto, limites, x, y)
        } else {
            null
        }
        val indiceCaractere = indiceExato ?: indiceEstimado ?: 0
        val metodoPosicao = when {
            indiceExato != null -> MetodoPosicao.COORDENADAS_CARACTERE
            indiceEstimado != null -> MetodoPosicao.ESTIMATIVA_ALTURA_BLOCO
            else -> MetodoPosicao.INICIO_BLOCO
        }
        return TextoSelecionado(
            texto = texto,
            inicioDaFrase = inicioDaFrase(texto, indiceCaractere),
            metodoPosicao = metodoPosicao,
            limitesNaTela = limites,
            limitesCaracteres = limitesCaracteres.orEmpty(),
        )
    }

    private fun obterPosicoesCaracteres(
        no: AccessibilityNodeInfo,
        texto: String,
    ): List<Rect?>? {
        val chave = AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY
        if (chave !in no.availableExtraData) return null

        val tamanhoMaximo = AccessibilityNodeInfo
            .EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_MAX_LENGTH
        if (tamanhoMaximo <= 0) return null

        val locaisPorCaractere = MutableList<Rect?>(texto.length) { null }
        var inicio = 0
        while (inicio < texto.length) {
            val quantidade = minOf(tamanhoMaximo, texto.length - inicio)
            val argumentos = Bundle().apply {
                putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, inicio)
                putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, quantidade)
            }
            if (no.refreshWithExtraData(chave, argumentos)) {
                val locais = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    no.extras.getParcelableArray(chave, RectF::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    no.extras.getParcelableArray(chave)
                }
                if (locais != null) {
                    for (indiceLocal in 0 until minOf(locais.size, quantidade)) {
                        val retangulo = locais[indiceLocal] as? RectF ?: continue
                        if (retangulo.isEmpty) continue
                        locaisPorCaractere[inicio + indiceLocal] = Rect(
                            retangulo.left.roundToInt(),
                            retangulo.top.roundToInt(),
                            retangulo.right.roundToInt(),
                            retangulo.bottom.roundToInt(),
                        )
                    }
                }
            }
            inicio += quantidade
        }
        return locaisPorCaractere.takeIf { lista -> lista.any { it != null } }
    }

    private fun encontrarCaractereMaisProximo(
        locais: List<Rect?>?,
        x: Int,
        y: Int,
    ): Int? {
        var melhorIndice: Int? = null
        var menorDistancia = Long.MAX_VALUE
        locais?.forEachIndexed { index, limites ->
            if (limites == null) return@forEachIndexed
            val distancia = distanciaAoPontoQuadrada(limites, x, y)
            if (distancia < menorDistancia) {
                melhorIndice = index
                menorDistancia = distancia
            }
        }
        return melhorIndice
    }

    private fun estimarCaracterePelaAltura(
        texto: String,
        limites: Rect,
        x: Int,
        y: Int,
    ): Int? {
        if (texto.isEmpty() || limites.width() <= 0 || limites.height() <= 0) return null

        val linhasExplicitas = texto.count { it == '\n' } + 1
        val linhasPelaGeometria = sqrt(
            texto.length.toDouble() * limites.height() / limites.width() * 0.42,
        ).roundToInt()
        val quantidadeLinhas = maxOf(linhasExplicitas, linhasPelaGeometria)
            .coerceIn(1, texto.length)
        val fracaoY = ((y - limites.top).toDouble() / limites.height())
            .coerceIn(0.0, 0.999999)
        val linha = (fracaoY * quantidadeLinhas).toInt()
        val fracaoX = ((x - limites.left).toDouble() / limites.width())
            .coerceIn(0.0, 0.999999)
        val inicioLinha = (texto.length.toLong() * linha / quantidadeLinhas).toInt()
        val fimLinha = (texto.length.toLong() * (linha + 1) / quantidadeLinhas).toInt()

        return (inicioLinha + ((fimLinha - inicioLinha) * fracaoX).toInt())
            .coerceIn(0, texto.lastIndex)
    }

    private fun inicioDaFrase(texto: String, indice: Int): Int {
        var inicio = 0
        for (posicao in indice - 1 downTo 0) {
            if (texto[posicao] == '.' || texto[posicao] == '!' ||
                texto[posicao] == '?' || texto[posicao] == '\n'
            ) {
                inicio = posicao + 1
                break
            }
        }
        while (inicio < texto.length && texto[inicio].isWhitespace()) inicio++
        return inicio
    }

    @Suppress("DEPRECATION")
    private fun reciclarNo(no: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) no.recycle()
    }

    private fun cancelarSelecao(mensagem: Int) {
        ocrRequestId++
        cancelarCamadaSelecao()
        ultimaSelecao = null
        statusCaptura = mensagem
        retomarBolinha()
    }

    private fun cancelarCamadaSelecao() {
        timeoutSelecao?.let(mainHandler::removeCallbacks)
        timeoutSelecao = null
        val camada = camadaSelecao ?: return
        camadaSelecao = null
        windowManager.removeView(camada)
    }

    private fun mostrarFeedback(captura: TextoSelecionado?, mensagem: Int? = null) {
        cancelarCamadaFeedback()

        val camada = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        camada.addView(
            criarMensagemFeedback(
                captura,
                mensagem,
                feedbackMetodo,
                feedbackCodigoErroCaptura,
            ),
            FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply {
                setMargins(16.dpToPx(), 48.dpToPx(), 16.dpToPx(), 0)
            },
        )

        val parametros = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        windowManager.addView(camada, parametros)
        camadaFeedback = camada
        camada.post {
            if (camadaFeedback !== camada) return@post
            val localizacao = IntArray(2)
            camada.getLocationOnScreen(localizacao)
            val metricas = resources.displayMetrics
            if (BuildConfig.DEBUG) {
                Log.d(
                    OCR_GEOMETRY_LOG_TAG,
                    "feedbackMethod=${captura?.metodoPosicao ?: "error"} " +
                        "overlayLocationOnScreen=(${localizacao[0]},${localizacao[1]}) " +
                        "overlaySize=${camada.width}x${camada.height} " +
                        "displayMetrics=${metricas.widthPixels}x${metricas.heightPixels} " +
                        "screenBounds=${limitesDaTela()}",
                )
            }
            timeoutFeedback = Runnable {
                cancelarCamadaFeedback()
                retomarBolinha()
            }.also { mainHandler.postDelayed(it, FEEDBACK_DURATION_MS) }
        }
    }

    private fun criarMensagemFeedback(
        captura: TextoSelecionado?,
        mensagem: Int?,
        metodo: String?,
        codigoErroCaptura: Int?,
    ): View =
        TextView(this).apply {
            val resultado = captura?.let {
                getString(R.string.selection_feedback_found, primeirasPalavras(it.texto))
            } ?: getString(mensagem ?: R.string.selection_feedback_not_found)
            val diagnostico = when {
                codigoErroCaptura != null ->
                    getString(R.string.selection_feedback_capture_error, codigoErroCaptura)
                metodo != null -> getString(R.string.selection_feedback_method, metodo)
                else -> ""
            }
            text = listOf(resultado, diagnostico).filter { it.isNotBlank() }.joinToString("\n")
            textSize = 14f
            setTextColor(Color.rgb(39, 69, 51))
            setPadding(16.dpToPx(), 12.dpToPx(), 16.dpToPx(), 12.dpToPx())
            background = GradientDrawable().apply {
                setColor(Color.rgb(239, 247, 241))
                cornerRadius = 16.dpToPx().toFloat()
            }
            elevation = 8.dpToPx().toFloat()
        }

    private fun primeirasPalavras(texto: String): String {
        val palavras = texto.trim().split(Regex("\\s+"))
        val trecho = palavras.take(8).joinToString(" ")
        return if (palavras.size > 8) "$trecho..." else trecho
    }

    private fun atualizarDestaqueFrase() {
        val selecao = selecaoLeituraAtual
        val intervalo = intervaloFraseAtual
        if (!estaLendo || selecao == null || intervalo == null) {
            mostrarDestaqueFrase(emptyList())
            return
        }
        mostrarDestaqueFrase(limitesDaFrase(selecao, intervalo))
    }

    private fun limitesDaFrase(selecao: TextoSelecionado, intervalo: IntRange): List<Rect> {
        val inicio = intervalo.first.coerceIn(0, selecao.texto.length)
        val fim = (intervalo.last + 1).coerceIn(inicio, selecao.texto.length)
        if (fim <= inicio) return emptyList()

        if (selecao.metodoPosicao == MetodoPosicao.OCR) {
            val linhas = selecao.palavrasOcr
                .filter { it.inicio < fim && it.fim > inicio }
                .groupBy { it.linha }
                .toSortedMap()
                .values
                .mapNotNull { palavras ->
                    palavras.map { it.limitesNaTela }.reduceOrNull { total, proxima ->
                        Rect(total).apply { union(proxima) }
                    }
                }
            if (linhas.isNotEmpty()) return linhas
        } else {
            val caracteres = (inicio until minOf(fim, selecao.limitesCaracteres.size))
                .mapNotNull { selecao.limitesCaracteres[it] }
            if (caracteres.isNotEmpty()) return agruparLimitesPorLinha(caracteres)
        }

        return estimarLimitesDaFrase(selecao, inicio, fim)
    }

    private fun agruparLimitesPorLinha(limites: List<Rect>): List<Rect> {
        val linhas = mutableListOf<Rect>()
        for (limite in limites.filterNot { it.isEmpty }.sortedBy { it.centerY() }) {
            val linha = linhas.lastOrNull()
            val tolerancia = maxOf(
                4.dpToPx().toFloat(),
                minOf(linha?.height() ?: limite.height(), limite.height()) * 0.35f,
            )
            if (linha != null && kotlin.math.abs(linha.centerY() - limite.centerY()) <= tolerancia) {
                linha.union(limite)
            } else {
                linhas += Rect(limite)
            }
        }
        return linhas
    }

    private fun estimarLimitesDaFrase(
        selecao: TextoSelecionado,
        inicio: Int,
        fim: Int,
    ): List<Rect> {
        val texto = selecao.texto
        val bloco = selecao.limitesNaTela
        if (texto.isEmpty() || bloco.isEmpty || bloco.width() <= 0 || bloco.height() <= 0) {
            return emptyList()
        }
        val linhasExplicitas = texto.count { it == '\n' } + 1
        val linhasPelaGeometria = sqrt(
            texto.length.toDouble() * bloco.height() / bloco.width() * 0.42,
        ).roundToInt()
        val quantidadeLinhas = maxOf(linhasExplicitas, linhasPelaGeometria)
            .coerceIn(1, texto.length)
        val limites = mutableListOf<Rect>()

        for (linha in 0 until quantidadeLinhas) {
            val inicioLinha = texto.length.toLong() * linha / quantidadeLinhas
            val fimLinha = texto.length.toLong() * (linha + 1) / quantidadeLinhas
            val inicioTrecho = maxOf(inicio.toLong(), inicioLinha)
            val fimTrecho = minOf(fim.toLong(), fimLinha)
            if (fimTrecho <= inicioTrecho || fimLinha <= inicioLinha) continue

            val topo = bloco.top + bloco.height() * linha / quantidadeLinhas
            val baixo = bloco.top + bloco.height() * (linha + 1) / quantidadeLinhas
            val esquerda = bloco.left +
                (bloco.width().toLong() * (inicioTrecho - inicioLinha) / (fimLinha - inicioLinha))
                    .toInt()
            val direita = bloco.left +
                (bloco.width().toLong() * (fimTrecho - inicioLinha) / (fimLinha - inicioLinha))
                    .toInt()
            if (direita > esquerda && baixo > topo) {
                limites += Rect(esquerda, topo, direita, baixo)
            }
        }
        return limites
    }

    private fun mostrarDestaqueFrase(limitesFrase: List<Rect>) {
        if (limitesFrase.isEmpty()) {
            camadaDestaqueFrase?.visibility = View.GONE
            wordRenderRequestId++
            return
        }

        val camada = camadaDestaqueFrase ?: FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }.also { novaCamada ->
            val retangulosFrase = FrameLayout(this)
            val retangulosPalavra = FrameLayout(this)
            novaCamada.addView(
                retangulosFrase,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            novaCamada.addView(
                retangulosPalavra,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            val parametros = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            windowManager.addView(novaCamada, parametros)
            camadaDestaqueFrase = novaCamada
            camadaRetangulosFrase = retangulosFrase
            camadaDestaquePalavra = retangulosPalavra
        }
        val retangulosFrase = camadaRetangulosFrase ?: return
        val retangulosPalavra = camadaDestaquePalavra ?: return
        retangulosFrase.removeAllViews()
        retangulosPalavra.removeAllViews()
        wordRenderRequestId++
        camada.visibility = View.VISIBLE
        val renderId = ++phraseRenderRequestId
        camada.post {
            if (camadaDestaqueFrase !== camada || renderId != phraseRenderRequestId) {
                return@post
            }
            val localizacao = IntArray(2)
            camada.getLocationOnScreen(localizacao)
            val limitesOverlay = Rect(
                localizacao[0],
                localizacao[1],
                localizacao[0] + camada.width,
                localizacao[1] + camada.height,
            )
            if (BuildConfig.DEBUG) {
                Log.d(
                    "LeitorFrase",
                    "overlayLocationOnScreen=(${localizacao[0]},${localizacao[1]}) " +
                        "overlaySize=${camada.width}x${camada.height} " +
                        "phraseRects=${limitesFrase.size}",
                )
            }
            for (limiteOriginal in limitesFrase) {
                val limite = Rect(limiteOriginal)
                if (!limite.intersect(limitesOverlay) || limite.isEmpty) continue
                val destaque = View(this).apply {
                    background = GradientDrawable().apply {
                        setColor(Color.argb(100, 177, 235, 190))
                        cornerRadius = 3.dpToPx().toFloat()
                    }
                }
                retangulosFrase.addView(
                    destaque,
                    FrameLayout.LayoutParams(limite.width(), limite.height()).apply {
                        leftMargin = limite.left - limitesOverlay.left
                        topMargin = limite.top - limitesOverlay.top
                    },
                )
            }
            if (retangulosFrase.childCount == 0) camada.visibility = View.GONE
        }
    }

    private fun mostrarDestaquePalavra(limitesPalavra: List<Rect>) {
        val camada = camadaDestaqueFrase ?: return
        val retangulosPalavra = camadaDestaquePalavra ?: return
        val renderId = ++wordRenderRequestId
        camada.post {
            if (camadaDestaqueFrase !== camada ||
                camadaDestaquePalavra !== retangulosPalavra ||
                renderId != wordRenderRequestId
            ) return@post

            val localizacao = IntArray(2)
            camada.getLocationOnScreen(localizacao)
            val limitesOverlay = Rect(
                localizacao[0],
                localizacao[1],
                localizacao[0] + camada.width,
                localizacao[1] + camada.height,
            )
            val limitesVisiveis = limitesPalavra.mapNotNull { original ->
                val limite = Rect(original)
                limite.takeIf { it.intersect(limitesOverlay) && !it.isEmpty }
            }

            while (retangulosPalavra.childCount < limitesVisiveis.size) {
                retangulosPalavra.addView(
                    View(this).apply {
                        background = GradientDrawable().apply {
                            setColor(Color.argb(210, 35, 145, 65))
                            cornerRadius = 3.dpToPx().toFloat()
                        }
                    },
                    FrameLayout.LayoutParams(0, 0),
                )
            }
            for (indice in 0 until retangulosPalavra.childCount) {
                val destaque = retangulosPalavra.getChildAt(indice)
                val limite = limitesVisiveis.getOrNull(indice)
                if (limite == null) {
                    destaque.visibility = View.GONE
                    continue
                }
                destaque.visibility = View.VISIBLE
                destaque.layoutParams = FrameLayout.LayoutParams(
                    limite.width(),
                    limite.height(),
                ).apply {
                    leftMargin = limite.left - limitesOverlay.left
                    topMargin = limite.top - limitesOverlay.top
                }
            }
        }
    }

    private fun limparDestaqueFrase() {
        phraseRenderRequestId++
        wordRenderRequestId++
        camadaDestaqueFrase?.let(windowManager::removeView)
        camadaDestaqueFrase = null
        camadaRetangulosFrase = null
        camadaDestaquePalavra = null
        selecaoLeituraAtual = null
        intervaloFraseAtual = null
        textoRoladoDuranteLeitura = false
    }

    @Suppress("DEPRECATION")
    private fun tamanhoDisplayReal(): Point =
        Point().also { windowManager.defaultDisplay.getRealSize(it) }

    private fun limitesDaTela(): Rect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Rect(windowManager.currentWindowMetrics.bounds)
        }

        val tamanho = tamanhoDisplayReal()
        return Rect(0, 0, tamanho.x, tamanho.y)
    }

    private fun cancelarCamadaFeedback() {
        timeoutFeedback?.let(mainHandler::removeCallbacks)
        timeoutFeedback = null
        val camada = camadaFeedback ?: return
        camadaFeedback = null
        windowManager.removeView(camada)
    }

    private fun retomarBolinha() {
        if (!bolinhaSuspensa) return
        bolinhaSuspensa = false
        startService(
            Intent(this, LeitorBubbleService::class.java)
                .setAction(LeitorBubbleService.ACTION_RESUME),
        )
    }

    private fun Int.dpToPx(): Int =
        (this * resources.displayMetrics.density).toInt()
}

package com.exemplo.leitordevoz

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.util.Log
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.FrameLayout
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
    val limitesNaCaptura: Rect,
    val limitesNaTela: Rect,
)

private data class TrechoFala(
    val texto: String,
    val inicioDaFrase: Int,
    val fimDaFrase: Int,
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
        const val EXTRA_READING_ACTIVE = "com.exemplo.leitordevoz.EXTRA_READING_ACTIVE"

        private const val OCR_GEOMETRY_LOG_TAG = "LeitorOCRGeometry"
        private const val OCR_MAX_DISTANCE_DP = 180
        private const val MAX_TREE_NODES = 2_000
        private const val SELECTION_TIMEOUT_MS = 20_000L
        private const val FEEDBACK_DURATION_MS = 5_000L

        @Volatile
        var estaConectado = false
            private set

        @Volatile
        var estaLendo = false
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
    private var timeoutSelecao: Runnable? = null
    private var timeoutFeedback: Runnable? = null
    private var atualizacaoRolagem: Runnable? = null
    private var bolinhaSuspensa = false
    private var textRecognizer: TextRecognizer? = null
    private var ocrRequestId = 0L
    private var requestPosicaoOcr = 0L
    private var phraseRenderRequestId = 0L
    private var feedbackMetodo: String? = null
    private var feedbackCodigoErroCaptura: Int? = null
    private var noSelecaoAtual: AccessibilityNodeInfo? = null
    private var selecaoLeituraAtual: TextoSelecionado? = null
    private var intervaloFraseAtual: IntRange? = null
    private var textoRoladoDuranteLeitura = false
    private var textToSpeech: TextToSpeech? = null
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
            }
        }
    }

    private val progressoDaFala = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) = Unit

        override fun onDone(utteranceId: String) {
            mainHandler.post {
                if (utteranceAtivo != utteranceId || !estaLendo) return@post
                utteranceAtivo = null
                falarProximaFrase()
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

    private fun iniciarLeitura(selecao: TextoSelecionado) {
        pararLeitura(liberarNo = false)

        if (!ttsInicializado) {
            selecaoPendente = selecao
            atualizarEstadoLeitura(true)
            return
        }

        if (!vozPtBrOfflineDisponivel) {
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
            liberarNoSelecao()
            return
        }

        val mecanismo = textToSpeech ?: return
        val trecho = frasesPendentes.removeFirst()
        val intervalo = trecho.inicioDaFrase until trecho.fimDaFrase
        if (intervaloFraseAtual != intervalo) {
            intervaloFraseAtual = intervalo
            if (selecaoLeituraAtual?.metodoPosicao == MetodoPosicao.OCR &&
                textoRoladoDuranteLeitura
            ) {
                atualizarDestaqueFrase()
                atualizarPosicaoFraseOcr()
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
            if (utteranceAtivo != utteranceId) return@post
            mostrarAvisoTts(R.string.tts_playback_error)
            pararLeitura()
        }
    }

    private fun pararLeitura(liberarNo: Boolean = true) {
        val haviaLeitura = estaLendo || selecaoPendente != null || frasesPendentes.isNotEmpty()
        if (!haviaLeitura) {
            limparDestaqueFrase()
            if (liberarNo) liberarNoSelecao()
            return
        }

        leituraAtual++
        utteranceAtivo = null
        selecaoPendente = null
        frasesPendentes.clear()
        atualizarEstadoLeitura(false)
        textToSpeech?.stop()
        if (liberarNo) liberarNoSelecao()
    }

    private fun atualizarEstadoLeitura(ativa: Boolean) {
        if (estaLendo == ativa) return
        estaLendo = ativa
        if (!ativa) limparDestaqueFrase()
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
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED || !estaLendo) return
        textoRoladoDuranteLeitura = true
        atualizacaoRolagem?.let(mainHandler::removeCallbacks)
        atualizacaoRolagem = Runnable {
            if (!estaLendo) return@Runnable
            if (selecaoLeituraAtual?.metodoPosicao == MetodoPosicao.OCR) {
                atualizarPosicaoFraseOcr()
            } else {
                atualizarPosicaoFraseAcessibilidade()
            }
        }.also { mainHandler.postDelayed(it, 140L) }
    }

    override fun onInterrupt() {
        cancelarSelecao(R.string.selection_cancelled)
        pararLeitura()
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
        ocrRequestId++
        atualizacaoRolagem?.let(mainHandler::removeCallbacks)
        atualizacaoRolagem = null
        cancelarCamadaSelecao()
        cancelarCamadaFeedback()
        pararLeitura()
        retomarBolinha()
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
        estaConectado = false
    }

    private fun iniciarSelecao() {
        if (camadaSelecao != null) return

        liberarNoSelecao()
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
        if (captura.metodoPosicao == MetodoPosicao.OCR) liberarNoSelecao()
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

    private fun atualizarPosicaoFraseAcessibilidade() {
        val no = noSelecaoAtual
        val selecao = selecaoLeituraAtual ?: return
        if (no == null || !no.refresh()) {
            mostrarDestaqueFrase(emptyList())
            return
        }

        val limites = Rect()
        no.getBoundsInScreen(limites)
        val atualizada = selecao.copy(
            limitesNaTela = limites,
            limitesCaracteres = obterPosicoesCaracteres(no, selecao.texto).orEmpty(),
        )
        selecaoLeituraAtual = atualizada
        atualizarDestaqueFrase()
    }

    private fun atualizarPosicaoFraseOcr() {
        val selecao = selecaoLeituraAtual ?: return
        val intervalo = intervaloFraseAtual ?: return
        val requestId = ++requestPosicaoOcr
        mostrarDestaqueFrase(emptyList())
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val bitmap = try {
                            bitmapDaCaptura(screenshot)
                        } catch (erro: Exception) {
                            Log.e("LeitorOCR", "Falha ao atualizar posição da frase.", erro)
                            ocultarSelecaoOCRAtual(requestId)
                            return
                        }
                        val tamanhoDisplay = tamanhoDisplayReal()
                        val mapeamento = MapeamentoCapturaOcr(
                            larguraImagem = bitmap.width,
                            alturaImagem = bitmap.height,
                            limitesTela = Rect(0, 0, tamanhoDisplay.x, tamanhoDisplay.y),
                        )
                        val reconhecedor = textRecognizer ?: TextRecognition
                            .getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                            .also { textRecognizer = it }
                        try {
                            reconhecedor.process(InputImage.fromBitmap(bitmap, 0))
                                .addOnSuccessListener(mainExecutor) { resultado ->
                                    try {
                                        if (requestId != requestPosicaoOcr ||
                                            !estaLendo ||
                                            intervaloFraseAtual != intervalo
                                        ) return@addOnSuccessListener
                                        val frase = selecao.texto.substring(
                                            intervalo.first,
                                            intervalo.last + 1,
                                        )
                                        val caixas = limitesOcrDaFrase(
                                            resultado,
                                            frase,
                                            mapeamento,
                                        )
                                        mostrarDestaqueFrase(caixas)
                                    } finally {
                                        bitmap.recycle()
                                    }
                                }
                                .addOnFailureListener(mainExecutor) { erro ->
                                    bitmap.recycle()
                                    Log.e("LeitorOCR", "Falha ao localizar frase após rolagem.", erro)
                                    ocultarSelecaoOCRAtual(requestId)
                                }
                        } catch (erro: Exception) {
                            bitmap.recycle()
                            Log.e("LeitorOCR", "Falha ao iniciar atualização de frase.", erro)
                            ocultarSelecaoOCRAtual(requestId)
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        Log.w("LeitorOCR", "Screenshot para destaque recusado: $errorCode")
                        ocultarSelecaoOCRAtual(requestId)
                    }
                },
            )
        } catch (erro: Exception) {
            Log.e("LeitorOCR", "Não foi possível atualizar o destaque OCR.", erro)
            ocultarSelecaoOCRAtual(requestId)
        }
    }

    private fun ocultarSelecaoOCRAtual(requestId: Long) {
        if (requestId == requestPosicaoOcr && estaLendo) {
            mostrarDestaqueFrase(emptyList())
        }
    }

    private fun limitesOcrDaFrase(
        resultado: Text,
        frase: String,
        mapeamento: MapeamentoCapturaOcr,
    ): List<Rect> {
        val tokensFrase = tokensNormalizados(frase)
        if (tokensFrase.isEmpty()) return emptyList()

        val melhor = resultado.textBlocks
            .mapNotNull { bloco ->
                val candidato = criarCandidatoOcr(bloco, mapeamento) ?: return@mapNotNull null
                val indices = indicesCorrespondentes(candidato.palavras, tokensFrase)
                candidato to indices
            }
            .maxByOrNull { it.second.size }
            ?: return emptyList()
        val minimoCorrespondente = maxOf(1, (tokensFrase.size * 0.35f).roundToInt())
        if (melhor.second.size < minimoCorrespondente) return emptyList()

        return melhor.second
            .map { melhor.first.palavras[it] }
            .groupBy { it.linha }
            .toSortedMap()
            .values
            .mapNotNull { palavras ->
                palavras.map { it.limitesNaTela }.reduceOrNull { total, proxima ->
                    Rect(total).apply { union(proxima) }
                }
            }
    }

    private fun indicesCorrespondentes(
        palavras: List<PalavraOcrCandidata>,
        tokensFrase: List<String>,
    ): List<Int> {
        val tokensOcr = palavras.map { tokensNormalizados(it.texto).firstOrNull().orEmpty() }
        val quadro = Array(tokensOcr.size + 1) { IntArray(tokensFrase.size + 1) }
        for (i in 1..tokensOcr.size) {
            for (j in 1..tokensFrase.size) {
                quadro[i][j] = if (tokensOcr[i - 1] == tokensFrase[j - 1]) {
                    quadro[i - 1][j - 1] + 1
                } else {
                    maxOf(quadro[i - 1][j], quadro[i][j - 1])
                }
            }
        }

        val correspondencias = mutableListOf<Int>()
        var i = tokensOcr.size
        var j = tokensFrase.size
        while (i > 0 && j > 0) {
            when {
                tokensOcr[i - 1] == tokensFrase[j - 1] -> {
                    correspondencias += i - 1
                    i--
                    j--
                }
                quadro[i - 1][j] >= quadro[i][j - 1] -> i--
                else -> j--
            }
        }
        return correspondencias.asReversed()
    }

    private fun tokensNormalizados(texto: String): List<String> =
        Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() }

    private fun selecionarBlocoOcr(
        resultado: Text,
        x: Int,
        y: Int,
        mapeamento: MapeamentoCapturaOcr,
    ): TextoSelecionado? {
        val maisProximo = resultado.textBlocks
            .mapNotNull { criarCandidatoOcr(it, mapeamento) }
            .minByOrNull { distanciaAoPontoQuadrada(it.limites, x, y) }
            ?: return null
        val distanciaMaxima = (OCR_MAX_DISTANCE_DP * resources.displayMetrics.density).toInt()
        if (distanciaAoPontoQuadrada(maisProximo.limites, x, y) >
            distanciaMaxima.toLong() * distanciaMaxima
        ) return null

        val palavraTocada = maisProximo.palavras.minByOrNull {
            distanciaAoPontoQuadrada(it.limitesNaTela, x, y)
        } ?: return null
        if (BuildConfig.DEBUG) {
            Log.d(
                OCR_GEOMETRY_LOG_TAG,
                "ocrBlockCapture=${maisProximo.limitesNaCaptura} " +
                    "ocrBlockScreen=${maisProximo.limites} " +
                    "firstLineCapture=${maisProximo.limitesDasLinhasNaCaptura.firstOrNull()} " +
                    "lastLineCapture=${maisProximo.limitesDasLinhasNaCaptura.lastOrNull()} " +
                    "wordCount=${maisProximo.palavras.size}",
            )
            maisProximo.palavras.forEachIndexed { index, palavra ->
                Log.d(
                    OCR_GEOMETRY_LOG_TAG,
                    "wordBox[$index] capture=${palavra.limitesNaCaptura} " +
                        "screen=${palavra.limitesNaTela}",
                )
            }
            maisProximo.limitesDasLinhasNaCaptura.forEachIndexed { index, limites ->
                Log.d(OCR_GEOMETRY_LOG_TAG, "lineBox[$index] capture=$limites")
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

    private fun criarCandidatoOcr(
        bloco: Text.TextBlock,
        mapeamento: MapeamentoCapturaOcr,
    ): TextoOcrCandidato? {
        val texto = StringBuilder()
        val palavras = mutableListOf<PalavraOcrCandidata>()
        val limites = Rect()
        val limitesNaCaptura = Rect()
        val limitesDasLinhas = mutableListOf<Rect>()

        for ((indiceLinha, linha) in bloco.lines.withIndex()) {
            if (linhaOcrIgnorada(linha.text)) continue
            val limitesLinhaNaCaptura = Rect()
            for (elemento in linha.elements) {
                val palavra = elemento.text.trim()
                val caixa = elemento.boundingBox ?: continue
                if (palavra.isEmpty() || caixa.isEmpty) continue

                if (texto.isNotEmpty()) texto.append(' ')
                val inicio = texto.length
                texto.append(palavra)
                palavras += PalavraOcrCandidata(
                    texto = palavra,
                    inicio = inicio,
                    fim = texto.length,
                    linha = indiceLinha,
                    limitesNaCaptura = Rect(caixa),
                    limitesNaTela = mapeamento.paraTela(caixa),
                )
                if (limitesLinhaNaCaptura.isEmpty) {
                    limitesLinhaNaCaptura.set(caixa)
                } else {
                    limitesLinhaNaCaptura.union(caixa)
                }
                if (limites.isEmpty) limites.set(caixa) else limites.union(caixa)
                if (limitesNaCaptura.isEmpty) {
                    limitesNaCaptura.set(caixa)
                } else {
                    limitesNaCaptura.union(caixa)
                }
            }
            if (!limitesLinhaNaCaptura.isEmpty) {
                limitesDasLinhas += limitesLinhaNaCaptura
            }
        }

        if (texto.isEmpty() || palavras.isEmpty() || limites.isEmpty) return null
        return TextoOcrCandidato(
            texto = texto.toString(),
            palavras = palavras,
            limites = mapeamento.paraTela(limites),
            limitesNaCaptura = limitesNaCaptura,
            limitesDasLinhasNaCaptura = limitesDasLinhas,
        )
    }

    private fun linhaOcrIgnorada(texto: String): Boolean {
        val normalizada = Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(Locale.ROOT)
            .trim()
        if (normalizada.isEmpty()) return true
        if (normalizada in setOf(
                "responder", "curtir", "gostei", "nao gostei", "compartilhar",
                "traduzir", "ver traducao", "mais", "ver mais",
            )
        ) return true
        return normalizada.matches(Regex("@\\S+")) ||
            normalizada.matches(Regex("\\d+")) ||
            normalizada.matches(
                Regex("((ha|hace|ago)\\s+)?\\d+\\s*(s|min|h|d|sem|mes|ano|anos|weeks?|days?)",
                ),
            )
    }

    private fun concluirFalhaOcr(requestId: Long, mensagem: Int, errorCode: Int? = null) {
        if (requestId != ocrRequestId) return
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
        liberarNoSelecao()
        noSelecaoAtual = AccessibilityNodeInfo(no)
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

    private fun liberarNoSelecao() {
        noSelecaoAtual?.let(::reciclarNo)
        noSelecaoAtual = null
    }

    @Suppress("DEPRECATION")
    private fun reciclarNo(no: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) no.recycle()
    }

    private fun cancelarSelecao(mensagem: Int) {
        ocrRequestId++
        liberarNoSelecao()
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
            return
        }

        val camada = camadaDestaqueFrase ?: FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }.also { novaCamada ->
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
        }
        camada.removeAllViews()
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
                camada.addView(
                    destaque,
                    FrameLayout.LayoutParams(limite.width(), limite.height()).apply {
                        leftMargin = limite.left - limitesOverlay.left
                        topMargin = limite.top - limitesOverlay.top
                    },
                )
            }
            if (camada.childCount == 0) camada.visibility = View.GONE
        }
    }

    private fun limparDestaqueFrase() {
        requestPosicaoOcr++
        atualizacaoRolagem?.let(mainHandler::removeCallbacks)
        atualizacaoRolagem = null
        phraseRenderRequestId++
        camadaDestaqueFrase?.let(windowManager::removeView)
        camadaDestaqueFrase = null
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

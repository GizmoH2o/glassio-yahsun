package com.glasslauncher.tv.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.glasslauncher.tv.data.Glog

/** What the recogniser is asked for: free speech, in Glassio's language. */
internal fun voiceIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Lang.locale().toLanguageTag())

/** Whether the TV can listen for an app (its own screen isn't needed). */
internal fun canListen(ctx: Context): Boolean = runCatching { SpeechRecognizer.isRecognitionAvailable(ctx) }.getOrDefault(false)

/** The bars' heights in silence, of 118 (×scale); the voice makes them grow. */
private val BARS = intArrayOf(14, 26, 48, 70, 42, 88, 110, 75, 118, 90, 55, 100, 66, 35, 52, 24, 12)

/**
 * Search listening, over the whole screen: the words as they're heard, bars that move with the voice, and what else can
 * be said. [onHeard]: done, with the words. [onTvs]: this TV's recogniser won't work for an app, so its own screen has
 * to. OK stops listening (or, when nothing was heard, starts again); Back closes it.
 */
@Composable
internal fun VoiceListen(s: Float, picture: String, say: List<String>, onHeard: (String) -> Unit, onTvs: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var words by remember { mutableStateOf("") }
    var missed by remember { mutableStateOf(false) }
    val level = remember { mutableFloatStateOf(0f) }
    val heard by rememberUpdatedState(onHeard)
    val tvs by rememberUpdatedState(onTvs)
    val ear = remember { runCatching { SpeechRecognizer.createSpeechRecognizer(ctx) }.getOrNull() }
    fun listen() {
        words = ""; missed = false
        runCatching { ear!!.startListening(voiceIntent().putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)) }
            .onFailure { Glog.w("Voice", it); tvs() }
    }
    DisposableEffect(ear) {
        ear?.setRecognitionListener(object : RecognitionListener {
            private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            // (About -2 in silence to 10 for a loud voice.)
            override fun onRmsChanged(rmsdB: Float) { level.floatValue = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { level.floatValue = 0f }
            override fun onPartialResults(partialResults: Bundle?) { first(partialResults).let { if (it.isNotEmpty()) words = it } }
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onResults(results: Bundle?) { val w = first(results).ifEmpty { words }; if (w.isEmpty()) missed = true else heard(w) }
            override fun onError(error: Int) {
                level.floatValue = 0f
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (words.isEmpty()) missed = true else heard(words)
                    else -> { Glog.w("Voice", IllegalStateException("recogniser error $error")); tvs() }
                }
            }
        })
        onDispose { runCatching { ear?.destroy() } }
    }
    LaunchedEffect(Unit) { listen() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val req = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { req.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Ds.Bg).focusRequester(req).tvPress(onKey = backKey()) { if (missed) listen() else runCatching { ear?.stopListening() } }, contentAlignment = Alignment.Center) {
            if (picture.isNotBlank()) AsyncImage(remember(picture) { ImageRequest.Builder(ctx).data(picture).size(1280, 720).build() }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color(0xFF0A1417).copy(alpha = if (LocalHighContrast.current) 0.88f else 0.74f)))
            Column(Modifier.padding(horizontal = (EDGE * s).dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((26 * s).dp)) {
                Text(if (missed) "I didn't catch that" else "Listening", color = Color.White, fontSize = (15.5f * s).sp, fontWeight = FontWeight.SemiBold)
                VoiceBars(level, moving = !missed, s)
                val long = words.length > 34
                RawText(words.ifEmpty { if (missed) Lang.tr("Press OK to try again") else " " }, color = Color.White, fontSize = ((if (missed) 24f else if (long) 28.5f else 44f) * s).sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (say.isNotEmpty()) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((12 * s).dp)) {
                    Text("You can also say", color = Color.White.copy(alpha = 0.85f), fontSize = (12.5f * s).sp)
                    Row(horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                        say.forEach { RawText(it, color = Color.White, fontSize = (14.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.clip(Ds.Pill).background(Color.White.copy(alpha = 0.14f)).padding(horizontal = (15 * s).dp, vertical = (8 * s).dp)) }
                    }
                }
            }
        }
    }
}

/** The bars: each rises with the voice, a little out of step with the next; still with Reduce motion. */
@Composable
private fun VoiceBars(level: androidx.compose.runtime.FloatState, moving: Boolean, s: Float) {
    val still = LocalReduceMotion.current
    val shown = remember { mutableFloatStateOf(0f) }
    val at = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(moving, still) {
        if (!moving || still) { shown.floatValue = 0f; return@LaunchedEffect }
        while (true) androidx.compose.runtime.withFrameNanos { t ->
            at.floatValue = (t / 1_000_000L % 100_000L) / 1000f
            shown.floatValue += (level.floatValue - shown.floatValue) * 0.25f
        }
    }
    Canvas(Modifier.width((17 * 7 * s + 16 * 6 * s).dp).height((118 * s).dp)) {
        val w = 7 * s * density; val gap = 6 * s * density
        for (i in BARS.indices) {
            val wave = if (moving && !still) (kotlin.math.sin(at.floatValue * 5.2f + i * 0.9f) + 1f) / 2f else 0.5f
            val part = if (!moving) 0.12f else 0.22f + 0.1f * wave + 0.68f * shown.floatValue * (0.55f + 0.45f * wave)
            val h = maxOf(w, BARS[i] * s * density * part.coerceIn(0f, 1f))
            drawRoundRect(Color.White, Offset(i * (w + gap), (size.height - h) / 2f), Size(w, h), CornerRadius(w / 2f))
        }
    }
}

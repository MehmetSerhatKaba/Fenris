package com.inknote.ink

import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import com.inknote.model.Stroke
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Seçilen kalem çizgilerini (el yazısını) metne çevirir.
 * ML Kit Digital Ink Recognition tamamen cihaz üzerinde çalışır;
 * yalnızca ilgili dil modeli ilk kullanımda bir kere indirilir (~20 MB).
 */
object HandwritingRecognizer {

    private val recognizers = HashMap<String, DigitalInkRecognizer>()
    private val modelManager by lazy { RemoteModelManager.getInstance() }

    /** Uygulamada sunulan diller. languageTag ML Kit'in beklediği BCP-47 koduna yakın olmalı. */
    enum class Lang(val languageTag: String, val label: String) {
        TURKISH("tr", "Türkçe"),
        ENGLISH("en", "İngilizce")
    }

    private fun recognizerFor(lang: Lang): Pair<DigitalInkRecognizer, DigitalInkRecognitionModel>? {
        val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(lang.languageTag) ?: return null
        val model = DigitalInkRecognitionModel.builder(id).build()
        val key = lang.languageTag
        val recognizer = recognizers.getOrPut(key) {
            DigitalInkRecognition.getClient(
                DigitalInkRecognizerOptions.builder(model).build()
            )
        }
        return recognizer to model
    }

    /** Model cihazda yoksa indirir. Sadece Wi-Fi'de indirmek istersen requireWifi = true yap. */
    suspend fun ensureModelDownloaded(lang: Lang, requireWifi: Boolean = false): Boolean {
        val (_, model) = recognizerFor(lang) ?: return false
        val conditions = DownloadConditions.Builder()
            .apply { if (requireWifi) requireWifi() }
            .build()
        return suspendCancellableCoroutine { cont ->
            modelManager.download(model, conditions)
                .addOnSuccessListener { if (cont.isActive) cont.resume(true) }
                .addOnFailureListener { if (cont.isActive) cont.resume(false) }
        }
    }

    suspend fun isModelDownloaded(lang: Lang): Boolean {
        val (_, model) = recognizerFor(lang) ?: return false
        return suspendCancellableCoroutine { cont ->
            modelManager.isModelDownloaded(model)
                .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                .addOnFailureListener { if (cont.isActive) cont.resume(false) }
        }
    }

    /**
     * Seçilen çizgileri tek bir el yazısı örneği olarak gönderir ve
     * en olası metin sonucunu döndürür. Boş/anlamsızsa null döner.
     */
    suspend fun recognize(strokes: List<Stroke>, lang: Lang = Lang.TURKISH): String? {
        if (strokes.isEmpty()) return null
        val (recognizer, _) = recognizerFor(lang) ?: return null

        val inkBuilder = Ink.builder()
        for (s in strokes) {
            if (s.points.isEmpty()) continue
            val strokeBuilder = Ink.Stroke.builder()
            for (p in s.points) {
                strokeBuilder.addPoint(Ink.Point.create(p.x, p.y, p.t))
            }
            inkBuilder.addStroke(strokeBuilder.build())
        }
        val ink = inkBuilder.build()

        return suspendCancellableCoroutine { cont ->
            recognizer.recognize(ink)
                .addOnSuccessListener { result ->
                    val best = result.candidates.firstOrNull()?.text
                    if (cont.isActive) cont.resume(best?.takeIf { it.isNotBlank() })
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }
    }

    fun close() {
        recognizers.values.forEach { it.close() }
        recognizers.clear()
    }
}

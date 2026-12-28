package app.chan24.android.presentation

import android.content.Context
import android.os.CancellationSignal
import android.view.translation.TranslationContext
import android.view.translation.TranslationManager
import android.view.translation.TranslationRequest
import android.view.translation.TranslationRequestValue
import android.view.translation.TranslationResponse
import android.view.translation.TranslationSpec
import android.view.translation.Translator
import android.icu.util.ULocale
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Android system on-device translation, English to Russian; no text is sent to a web API. */
@RequiresApi(31)
internal object AndroidSystemPostTranslator {
    private val mutex = Mutex()
    @Volatile private var cachedTranslator: Translator? = null

    suspend fun translate(context: Context, requests: List<TranslationText>): Map<String, String> {
        if (requests.isEmpty()) return emptyMap()
        return mutex.withLock {
            val appContext = context.applicationContext
            val manager = appContext.getSystemService(TranslationManager::class.java)
                ?: throw IllegalStateException("На устройстве нет системной службы офлайн-перевода.")
            val translator = cachedTranslator?.takeUnless { it.isDestroyed }
                ?: createTranslator(manager, appContext).also { cachedTranslator = it }

            val translated = linkedMapOf<String, String>()
            try {
                ThreadTranslationPlan.batches(requests).forEach { batch ->
                    val request = TranslationRequest.Builder()
                        .setTranslationRequestValues(
                            batch.map { TranslationRequestValue.forText(it.value) }.toMutableList()
                        ).build()
                    val response = translateBatch(translator, appContext, request)
                    if (response.translationStatus != TranslationResponse.TRANSLATION_STATUS_SUCCESS) {
                        throw IllegalStateException("На устройстве недоступен офлайн-перевод с английского на русский.")
                    }
                    val values = response.translationResponseValues
                    batch.forEachIndexed { index, item ->
                        val value = values.get(index)?.text?.toString()?.takeIf { it.isNotBlank() }
                            ?: throw IllegalStateException("Системный переводчик вернул неполный результат.")
                        translated[item.id] = value
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IllegalStateException) {
                if (translator.isDestroyed) cachedTranslator = null
                throw error
            }
            translated
        }
    }

    private suspend fun createTranslator(manager: TranslationManager, context: Context): Translator =
        suspendCancellableCoroutine { continuation ->
            val source = TranslationSpec(ULocale.forLanguageTag("en"), TranslationSpec.DATA_FORMAT_TEXT)
            val target = TranslationSpec(ULocale.forLanguageTag("ru"), TranslationSpec.DATA_FORMAT_TEXT)
            val translationContext = TranslationContext.Builder(source, target).build()
            try {
                manager.createOnDeviceTranslator(translationContext, context.mainExecutor) { created ->
                    if (created == null) {
                        if (continuation.isActive) continuation.resumeWithException(
                            IllegalStateException("Системный переводчик недоступен. Проверьте поддержку офлайн-перевода на устройстве.")
                        )
                    } else if (continuation.isActive) continuation.resume(created) else created.destroy()
                }
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }

    private suspend fun translateBatch(
        translator: Translator,
        context: Context,
        request: TranslationRequest
    ): TranslationResponse = suspendCancellableCoroutine { continuation ->
        val cancellation = CancellationSignal()
        continuation.invokeOnCancellation { cancellation.cancel() }
        try {
            translator.translate(request, cancellation, context.mainExecutor) { response ->
                if (continuation.isActive) continuation.resume(response)
            }
        } catch (error: Exception) {
            if (continuation.isActive) continuation.resumeWithException(error)
        }
    }
}

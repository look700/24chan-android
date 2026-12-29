package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.foundation.horizontalScroll
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Close
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.chan24.android.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.UUID
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun CaptchaBitmap(bytes: ByteArray, maxDimension: Int, modifier: Modifier = Modifier) {
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = bytes,
        key2 = maxDimension
    ) {
        value = withContext(kotlinx.coroutines.Dispatchers.Default) {
            decodeCaptchaBitmap(bytes, maxDimension)?.asImageBitmap()
        }
    }
    image?.let {
        Image(
            bitmap = it,
            contentDescription = null,
            modifier = modifier,
            contentScale = androidx.compose.ui.layout.ContentScale.Fit
        )
    }
}

internal fun decodeCaptchaBitmap(bytes: ByteArray, maxDimension: Int): Bitmap? {
    if (bytes.isEmpty() || maxDimension <= 0) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
        sample *= 2
    }
    return BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size,
        BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    )
}

internal fun stripPostingImageMetadata(bytes: ByteArray, mime: String): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
    if(bounds.outWidth<=0 || bounds.outHeight<=0) return bytes
    var sample = 1
    while(maxOf(bounds.outWidth/sample,bounds.outHeight/sample)>4096) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val source = BitmapFactory.decodeByteArray(bytes,0,bytes.size,options) ?: return bytes
    val longest = maxOf(source.width,source.height)
    val scale = minOf(1f,2560f / longest.coerceAtLeast(1))
    val bitmap = if(scale < 1f) Bitmap.createScaledBitmap(source,(source.width*scale).toInt().coerceAtLeast(1),(source.height*scale).toInt().coerceAtLeast(1),true) else source
    return try {
        val output=java.io.ByteArrayOutputStream()
        val format=if(mime=="image/png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        bitmap.compress(format,90,output)
        output.toByteArray().takeIf { it.isNotEmpty() } ?: bytes
    } finally {
        if(bitmap!==source) bitmap.recycle()
        source.recycle()
    }
}


internal object FourChanPostRequestPolicy {
    fun isSubmissionRequest(rawUrl: String, method: String, board: String): Boolean {
        if (!method.equals("POST", ignoreCase = true) || !board.matches(Regex("[a-zA-Z0-9]+"))) return false
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1, 443) &&
            uri.host?.lowercase() in setOf("sys.4chan.org", "sys.4channel.org") &&
            uri.rawQuery == null && uri.rawFragment == null && uri.path == "/" + board + "/post"
    }
}

internal data class FourChanSubmissionConfirmation(val threadNumber:Int,val postNumber:Int?)

internal object FourChanSubmissionConfirmationParser {
    fun parse(rawUrl:String,board:String,originalThread:Int):FourChanSubmissionConfirmation? {
        val uri=runCatching { URI(rawUrl) }.getOrNull() ?: return null
        val host=uri.host?.lowercase() ?: return null
        if(uri.scheme!="https" || uri.userInfo!=null || uri.port !in listOf(-1,443) ||
            host !in setOf("boards.4chan.org","boards.4channel.org") || originalThread<0) return null
        val parts=uri.path.split('/').filter { it.isNotEmpty() }
        if(parts.size<3 || parts[0]!=board || parts[1]!="thread") return null
        val number=parts[2].toIntOrNull()?.takeIf { it>0 } ?: return null
        val fragment=uri.rawFragment.orEmpty()
        val postValue=when {
            fragment.startsWith("p") || fragment.startsWith("q") -> fragment.drop(1)
            else -> fragment
        }
        val post=postValue.toIntOrNull()?.takeIf { it>0 }
        if(originalThread>0) {
            if(number!=originalThread || post==null) return null
            return FourChanSubmissionConfirmation(number,post)
        }
        return FourChanSubmissionConfirmation(number,post ?: number)
    }
}

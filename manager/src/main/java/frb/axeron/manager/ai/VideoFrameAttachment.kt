package frb.axeron.manager.ai

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.IOException

internal data class VideoFramePlan(val timeUs: Long, val width: Int, val height: Int) {
    companion object {
        fun fromMetadata(durationMs: Long, width: Int, height: Int, rotation: Int): VideoFramePlan {
            require(durationMs in 1..86_400_000)
            require(width in 1..4096 && height in 1..4096 && width.toLong() * height <= 3840L * 2160)
            val (x, y) = if (rotation == 90 || rotation == 270) height to width else width to height
            val edge = maxOf(768, x, y)
            return VideoFramePlan(durationMs * 500, (x * 768 / edge).coerceAtLeast(1), (y * 768 / edge).coerceAtLeast(1))
        }
    }
}

@RequiresApi(Build.VERSION_CODES.O_MR1)
internal fun loadVideoFrame(context: Context, uri: Uri): ChatImage {
    val retriever = MediaMetadataRetriever()
    try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            retriever.setDataSource(descriptor.fileDescriptor)
            val plan = VideoFramePlan.fromMetadata(
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0,
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0,
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0,
            )
            val bitmap = retriever.getScaledFrameAtTime(plan.timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, plan.width, plan.height)
                ?: throw IOException("Video has no readable frame")
            try {
                val bytes = ByteArrayOutputStream()
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, bytes)) throw IOException("Unable to encode frame")
                return ChatImage.read(bytes.toByteArray().inputStream())
            } finally {
                bitmap.recycle()
            }
        } ?: throw IOException("Unable to open video")
    } finally {
        retriever.release()
    }
}

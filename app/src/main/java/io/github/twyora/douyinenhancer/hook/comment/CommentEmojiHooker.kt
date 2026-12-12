package io.github.twyora.douyinenhancer.hook.comment

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.graphics.createBitmap
import com.highcapable.kavaref.extension.createInstance
import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import com.shakster.gifkt.GifEncoder
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinPackage
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.HookTransaction
import io.github.twyora.douyinenhancer.utils.Reflect.getField
import io.github.twyora.douyinenhancer.utils.Reflect.getStaticField
import io.github.twyora.douyinenhancer.utils.Reflect.invokeMethod
import io.github.twyora.douyinenhancer.utils.Reflect.invokeMethodOnly
import io.github.twyora.douyinenhancer.utils.Reflect.invokeMethodOnlyQuietly
import io.github.twyora.douyinenhancer.utils.Reflect.invokeStaticMethod
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod
import io.github.twyora.douyinenhancer.utils.Reflect.setField
import io.github.twyora.douyinenhancer.utils.crypto.md5Hex
import io.github.twyora.douyinenhancer.utils.file.MimeTypeDetector
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

@HookOnMainProcess
object CommentEmojiHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val verbose
        get() = !ConfigManager.module.verboseDisabled.value

    private val packageInstance
        get() = DouyinPackage.instance

    override fun onHook() {
        if (!ConfigManager.save.unlockCommentEmoji.value) {
            YLog.info("$TAG: unlock comment emoji is disabled, skipping hook")
            return
        }

        HookTransaction.begin {
            install {
                // Force "save to album" button visible for emoji comments.
                runCatching {
                    requireNotNull(
                        installSaveEmojiToAlbumButtonHook()
                    )
                }
            }
            install {
                // Before the save button's download callback fires, inject emoji URLs into
                // comment.imageList[0].downloadUrl so the downloader picks them up.
                // Without it: the downloader fetches nothing because imageList is empty.
                runCatching {
                    requireNotNull(
                        installClickSaveEmojiToAlbumButtonCallbackHook()
                    )
                }
            }
            install {
                // Intercept emoji download completion: detect real file type, convert video
                // to GIF if needed, copy to album, show result toast, skip original handler
                // — otherwise every downloaded emoji is saved as .png with MIME image/png.
                runCatching {
                    requireNotNull(
                        installEmojiDownloadedCallbackHook()
                    )
                }
            }
            install {
                // The host app does not implement createUri for some file types (e.g. heif), so it
                // returns no URI for them. This hook supplements that missing logic: when createUri
                // yields no URI, it builds one via getImageUri manually and also writes it into the
                // caller's out-parameter array.
                runCatching {
                    requireNotNull(
                        installCreateUriHook()
                    )
                }
            }
        }.onFailure { throwable ->
            YLog.error("$TAG: failed to install comment emoji hooks", throwable)
        }
    }

    private fun installSaveEmojiToAlbumButtonHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.saveImageActionItem.selfClass?.resolveMethod(
            packageInstance.saveImageActionItem.isVisible()
        )?.intercept {
            val comment = instance.getField(
                packageInstance.commentLongPressItemModel.commentActionParams()
            )?.getField(
                packageInstance.commentActionParams.comment()
            ) ?: run {
                YLog.error("$TAG: comment from save image action item is null")
                return@intercept proceed()
            }

            val emojiUrls = comment.getField(
                packageInstance.comment.emoji()
            )?.getField(
                packageInstance.emoji.animateUrl()
            )?.getField<List<String>>(
                packageInstance.urlModel.urlList()
            )?.takeIf {
                it.isNotEmpty()
            }?.also {
                if (verbose) {
                    YLog.debug("$TAG: emoji comment detected, forcing save image button visible")
                }
            }

            if (emojiUrls != null) {
                true
            } else {
                proceed()
            }
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to make save image button visible for emoji", throwable)
            }
        }
    }

    private fun installClickSaveEmojiToAlbumButtonCallbackHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.saveImageActionItem.selfClass?.resolveMethod(
            packageInstance.saveImageActionItem.onClick()
        )?.intercept {
            val comment = instance.getField(
                packageInstance.commentLongPressItemModel.commentActionParams()
            )?.getField(
                packageInstance.commentActionParams.comment()
            ) ?: run {
                YLog.error("$TAG: comment from ${instance::class.qualifiedName} is null")
                return@intercept proceed()
            }

            val emojiUrls = comment.getField(
                packageInstance.comment.emoji()
            )?.getField(
                packageInstance.emoji.animateUrl()
            )?.getField<List<String>>(
                packageInstance.urlModel.urlList()
            ) ?: return@intercept proceed()

            if (emojiUrls.isEmpty()) {
                YLog.warn("$TAG: emoji URL list is empty, skipping emoji injection")
                return@intercept proceed()
            }

            injectEmojiUrls(comment, emojiUrls)
            if (verbose) {
                YLog.debug("$TAG: injected ${emojiUrls.size} emoji URL(s) into comment")
            }

            proceed(arrayOf(0))
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to inject emoji URL(s) into save image download pipeline", throwable)
            }
        }
    }

    private fun installEmojiDownloadedCallbackHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.commentImageSaveDownloadListener.selfClass?.resolveMethod(
            packageInstance.commentImageSaveDownloadListener.onSuccessed()
        )?.intercept {
            val downloadInfo = args.firstOrNull {
                packageInstance.downloadInfo.selfClass?.isInstance(it) == true
            } ?: run {
                YLog.error("$TAG: downloadInfo not found in argument list")
                return@intercept proceed()
            }

            val dlUrl = downloadInfo.getField<String>(
                packageInstance.downloadInfo.url()
            ) ?: run {
                YLog.error("$TAG: download url from download info is null, skipping emoji handling")
                return@intercept proceed()
            }

            // downloaded file save path
            val sourcePath = downloadInfo.invokeMethod<String?>(
                packageInstance.downloadInfo.getTargetFilePath()
            ) ?: run {
                YLog.error("$TAG: downloaded emoji file path is null")
                return@intercept proceed()
            }
            val sourceFileInfo = MimeTypeDetector.default.detect(sourcePath).getOrThrow()
            YLog.info("$TAG: source MIME type: ${sourceFileInfo.mimeType}")

            val saveFilePrefix = "comment_${
                (dlUrl + System.currentTimeMillis().toString()).md5Hex()
            }"

            // prepare file to save
            var fileToSave = sourcePath
            var saveFileExt = sourceFileInfo.dotExtensions?.firstOrNull() ?: ".gif"
            var hasTempFile = false

            if (!sourceFileInfo.mimeType.startsWith("image/heif")) {
                YLog.warn("$TAG: not a gif file, MIME type: ${sourceFileInfo.mimeType}")
                return@intercept proceed()
            }

            YLog.info("$TAG: detected emoji file, MIME type: ${sourceFileInfo.mimeType}")

            // convert video source to GIF animation
            if (sourceFileInfo.mimeType == "image/heif-sequence") {
                YLog.info("$TAG: source MIME type is animated HEIF, converting to GIF")

                val gifTempPath = "${
                    packageInstance.ugFileUtils.selfClass?.invokeStaticMethod<String>(
                        packageInstance.ugFileUtils.getStorageDir(),
                        "/comment/images",
                        false
                    )
                }${File.separator}$saveFilePrefix.gif"

                if (convertMedia2Gif(sourcePath, gifTempPath)) {
                    fileToSave = gifTempPath
                    saveFileExt = ".gif"
                    hasTempFile = true
                } else {
                    YLog.error("$TAG: convert video to GIF failed, falling back to direct copy")
                }
            }

            // copy to album
            val saveFilePath = packageInstance.ugFileUtils.selfClass?.invokeStaticMethod<String>(
                packageInstance.ugFileUtils.getExternalStorageDir(),
                "/douyin/comment",
                false,
                false
            )?.let {
                "$it${File.separator}$saveFilePrefix$saveFileExt"
            }?.also {
                if (verbose) {
                    YLog.debug("$TAG: saving emoji to $it")
                }
            } ?: run {
                YLog.error("$TAG: album save path is null")
                return@intercept proceed()
            }

            val cpRet = packageInstance.ugFileUtils.selfClass?.invokeStaticMethod<Boolean>(
                packageInstance.ugFileUtils.copyFile(),
                fileToSave,
                saveFilePath,
                false,
                null,
                instance.getField(
                    packageInstance.commentImageSaveDownloadListener.listenerProviderParam()
                )?.getField(
                    packageInstance.listenerProviderParam.cert()
                )
            )

            // shows success dialog
            val context = instance.getField(
                packageInstance.commentImageSaveDownloadListener.listenerProviderParam()
            )?.getField<Context>(
                packageInstance.listenerProviderParam.context()
            ) ?: run {
                YLog.error("$TAG: Context from download listener is null")
                return@intercept proceed()
            }

            instance.invokeMethodOnly(
                packageInstance.commentImageSaveDownloadListener.notifyResult(),
                context,
                cpRet
            )

            if (hasTempFile) {
                File(fileToSave).delete()
            }

            null
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to run emoji download completion callback", throwable)
            }
        }
    }

    private fun installCreateUriHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.ugFileUtils.selfClass?.resolveMethod(
            packageInstance.ugFileUtils.createUri()
        )?.intercept {
            val uriRet = proceed<Uri?>()
            // original createUri succeeded
            if (uriRet != null && uriRet != Uri.EMPTY) {
                return@intercept uriRet
            }

            // original createUri failed; build a URI manually via getImageUri
            val filePath = args[0] as? String
            if (filePath.isNullOrEmpty()) {
                return@intercept uriRet
            }
            val fileExt = filePath.substringAfterLast('.', "")

            val fileMimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileExt)
            if (fileMimeType == null) {
                YLog.error("$TAG: createUri failed, unable to resolve MIME type")
                return@intercept uriRet
            } else if (
                !(fileMimeType.startsWith("image/") || fileMimeType.startsWith("video/"))
            ) {
                YLog.error(
                    "$TAG: MIME type restricted when invoking createUri: $fileMimeType"
                )
                return@intercept uriRet
            }

            val fileName = filePath.substring(filePath.lastIndexOf(File.separator) + 1)
            // ensure the virtual path has no leading '/' but strictly retains a trailing '/'.
            val fileRelPath = filePath.substring(
                1,
                filePath.lastIndexOf(File.separator) + 1
            )

            val context = packageInstance.ugFileUtils.selfClass?.getStaticField<Context>(
                packageInstance.ugFileUtils.context()
            ) ?: run {
                YLog.error("$TAG: Context from ugFileUtils is null")
                return@intercept uriRet
            }
            val tokenCert = args[3]

            val finalUri = packageInstance.ugFileUtils.selfClass?.invokeStaticMethod<Uri>(
                packageInstance.ugFileUtils.getImageUri(),
                context,
                fileName,
                fileMimeType,
                fileRelPath,
                tokenCert
            ) ?: run {
                YLog.error("$TAG: URI for $fileName is null")
                return@intercept uriRet
            }

            // replace the hook's return value with the URI we just created
            args.firstNotNullOfOrNull {
                @Suppress("UNCHECKED_CAST")
                it as? Array<Uri>
            }?.takeIf {
                it.isNotEmpty()
            }?.let {
                it[0] = finalUri
            }
            finalUri
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to build URI for image or video", throwable)
            }
        }
    }

    private fun injectEmojiUrls(comment: Any, emojiUrls: List<String>) {
        var imageList = comment.getField<List<*>>(
            packageInstance.comment.imageList()
        )
        if (imageList.isNullOrEmpty()) {
            val newStruct = packageInstance.commentImageStruct.selfClass?.createInstance()
            imageList = listOf(newStruct)
            comment.setField(
                packageInstance.comment.imageList(),
                imageList
            )
        }

        val targetStruct = imageList[0]
        var urlModel = targetStruct?.getField(
            packageInstance.commentImageStruct.downloadUrl()
        )
        if (urlModel == null) {
            urlModel = packageInstance.urlModel.selfClass?.createInstance()
            targetStruct?.setField(
                packageInstance.commentImageStruct.downloadUrl(),
                urlModel
            )
        }
        urlModel?.setField(packageInstance.urlModel.urlList(), emojiUrls)
    }

    private fun convertMedia2Gif(mediaPath: String, gifPath: String): Boolean {
        val heifImage = packageInstance.heifImage.selfClass?.invokeStaticMethod(
            packageInstance.heifImage.create(),
            File(mediaPath).readBytes()
        )
        if (heifImage == null) {
            YLog.error("$TAG: HeifImage from $mediaPath is null")
            return false
        }

        try {
            val frameCount = heifImage.invokeMethod<Int>(
                packageInstance.heifImage.getFrameCount()
            ) ?: run {
                YLog.error("$TAG: frame count is null")
                return false
            }
            val frameDuration = heifImage.invokeMethod<IntArray>(
                packageInstance.heifImage.getFrameDurations()
            ) ?: run {
                YLog.error("$TAG: frame durations is null")
                return false
            }
            val frameWidth = heifImage.invokeMethod<Int>(
                packageInstance.heifImage.getWidth()
            ) ?: run {
                YLog.error("$TAG: frame width is null")
                return false
            }
            val frameHeight = heifImage.invokeMethod<Int>(
                packageInstance.heifImage.getHeight()
            ) ?: run {
                YLog.error("$TAG: frame height is null")
                return false
            }

            YLog.info("$TAG: decoding HeifImage ${frameWidth}x$frameHeight, $frameCount frame(s)")

            GifEncoder(SystemFileSystem.sink(Path(gifPath)).buffered()).use { gifEncoder ->
                for (i in 0 until frameCount) {
                    val heifFrame = heifImage.invokeMethod(
                        packageInstance.heifImage.getFrame(),
                        i
                    )
                    if (heifFrame == null) {
                        YLog.warn("$TAG: frame $i is null, skipping")
                        continue
                    }

                    val frameBitmap = createBitmap(frameWidth, frameHeight)
                    try {
                        heifFrame.invokeMethodOnly(
                            packageInstance.heifFrame.renderFrame(),
                            frameWidth,
                            frameHeight,
                            frameBitmap
                        )
                        gifEncoder.writeFrame(frameBitmap, frameDuration[i].milliseconds)
                    } catch (e: Exception) {
                        YLog.error("$TAG: failed to render or write frame $i", e)
                    } finally {
                        heifFrame.invokeMethodOnlyQuietly(
                            packageInstance.heifFrame.dispose()
                        )
                        frameBitmap.recycle()
                    }
                }
            }
            return true
        } catch (e: Exception) {
            YLog.error("$TAG: convert media to gif failed", e)
            return false
        } finally {
            heifImage.invokeMethodOnlyQuietly(
                packageInstance.heifImage.dispose()
            )
        }
    }
}
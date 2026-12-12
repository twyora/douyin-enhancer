package io.github.twyora.douyinenhancer.hook.comment

import android.content.Context
import android.net.Uri
import com.highcapable.kavaref.extension.createInstance
import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinBaseHooker
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.HookTransaction
import io.github.twyora.douyinenhancer.utils.Reflect.getField
import io.github.twyora.douyinenhancer.utils.Reflect.invokeMethod
import io.github.twyora.douyinenhancer.utils.Reflect.invokeMethodOnly
import io.github.twyora.douyinenhancer.utils.Reflect.invokeStaticMethod
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod
import io.github.twyora.douyinenhancer.utils.Reflect.setField
import io.github.twyora.douyinenhancer.utils.crypto.md5Hex
import io.github.twyora.douyinenhancer.utils.file.MimeTypeDetector
import java.io.FileInputStream
import org.json.JSONObject

@HookOnMainProcess
object CommentAudioHooker : DouyinBaseHooker() {
    private val TAG = this::class.simpleName

    private val verbose
        get() = !ConfigManager.module.verboseDisabled.value

    override fun onHook() {
        if (!ConfigManager.save.downloadCommentAudio.value) {
            YLog.info("$TAG: download comment audio is disabled, skipping hook")
            return
        }

        HookTransaction.begin {
            install {
                installForceSaveImageVisibleHook()
            }
            install {
                installAddSaveImageToWhiteListHook()
            }
            install {
                installInjectAudioUrlOnSaveClickHook()
            }
            install {
                installSaveDownloadedAudioHook()
            }
        }.onFailure { throwable ->
            YLog.error("$TAG: failed to install comment audio hooks", throwable)
        }
    }

    private fun installForceSaveImageVisibleHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        // if the comment contains audio, show the save image button
        requireNotNull(
            douyin.saveImageActionItem.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            douyin.saveImageActionItem.isVisible()
        ).intercept {
            val visible = proceed<Boolean>()
            if (visible == true) {
                return@intercept visible
            }

            // if the comment contains audio, show the save image button
            val commentAudio = instance.getField(
                douyin.commentLongPressItemModel.commentActionParams()
            )?.getField(
                douyin.commentActionParams.comment()
            )?.getField(
                douyin.comment.commentAudio()
            )?.also {
                if (verbose) {
                    YLog.debug("$TAG: comment contains audio, showing save image button")
                }
            }

            if (commentAudio != null) {
                true
            } else {
                proceed()
            }
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to make save image button visible for audio", throwable)
            }
        }
    }

    private fun installAddSaveImageToWhiteListHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            douyin.commentLongPressWhiteListProvider.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            douyin.commentLongPressWhiteListProvider.buildWhiteList()
        ).intercept {
            @Suppress("UNCHECKED_CAST")
            val whiteList = proceed<MutableSet<String>>() ?: run {
                YLog.error("$TAG: white list is null")
                return@intercept null
            }
            if (whiteList.contains("save_image")) {
                return@intercept whiteList
            }

            args.firstOrNull {
                douyin.commentActionParams.selfClass?.isInstance(it) == true
            }?.getField(
                douyin.commentActionParams.comment()
            )?.getField(
                douyin.comment.commentAudio()
            )?.also {
                if (verbose) {
                    YLog.debug("$TAG: comment contains audio, added \"save_image\" to white list")
                }
            }?.let {
                whiteList.add("save_image")
            }

            whiteList
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to add \"save_image\" to white list", throwable)
            }
        }
    }

    private fun installInjectAudioUrlOnSaveClickHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            douyin.saveImageActionItem.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            douyin.saveImageActionItem.onClick()
        ).intercept {
            val comment = instance.getField(
                douyin.commentLongPressItemModel.commentActionParams()
            )?.getField(
                douyin.commentActionParams.comment()
            ) ?: run {
                YLog.error("$TAG: comment from save image action item is null")
                return@intercept proceed()
            }

            val commentAudioContent = comment.getField(
                douyin.comment.commentAudio()
            )?.getField<String>(
                douyin.commentAudioStruct.content()
            ) ?: return@intercept proceed()

            val commentAudioJson = runCatching {
                JSONObject(commentAudioContent)
            }.getOrElse {
                YLog.error("$TAG: failed to parse comment audio content as JSON", it)
                return@intercept proceed()
            }

            val firstCommentAudio = commentAudioJson.optJSONArray("video_list")?.optJSONObject(0) ?: run {
                YLog.error("$TAG: no video_list in comment audio content")
                return@intercept proceed()
            }
            val commentAudioMainUrl = firstCommentAudio.optString("main_url")
            val commentAudioBackupUrl = firstCommentAudio.optString("backup_url")
            val audioUrls = listOf(
                commentAudioMainUrl,
                commentAudioBackupUrl
            ).filter {
                !it.isNullOrBlank()
            }.ifEmpty {
                YLog.error("$TAG: no valid audio URL found in comment audio content, cannot inject")
                return@intercept proceed()
            }

            injectAudioUrl(comment, audioUrls)
            if (verbose) {
                YLog.debug("$TAG: injected ${audioUrls.size} audio URL(s) into comment")
            }

            proceed(arrayOf(0))
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to inject audio URLs into save image download pipeline", throwable)
            }
        }
    }

    private fun installSaveDownloadedAudioHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            douyin.commentImageSaveDownloadListener.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            douyin.commentImageSaveDownloadListener.onSuccessed()
        ).intercept {
            val downloadInfo = args.firstOrNull {
                douyin.downloadInfo.selfClass?.isInstance(it) == true
            } ?: run {
                YLog.error("$TAG: downloadInfo not found in argument list")
                return@intercept proceed()
            }

            val sourcePath = downloadInfo.invokeMethod<String>(
                douyin.downloadInfo.getTargetFilePath()
            ) ?: run {
                YLog.error("$TAG: downloaded audio file path is null")
                return@intercept proceed()
            }
            val ftypeInfo = MimeTypeDetector.default.detect(sourcePath).getOrThrow()

            val dlUrl = downloadInfo.getField<String>(
                douyin.downloadInfo.url()
            ) ?: run {
                YLog.error("$TAG: download url from download info is null")
                return@intercept proceed()
            }
            if (!ftypeInfo.mimeType.startsWith("audio/")) {
                YLog.warn("$TAG: not an audio file, MIME type: ${ftypeInfo.mimeType}")
                return@intercept proceed()
            }

            YLog.info("$TAG: detected audio file, MIME type: ${ftypeInfo.mimeType}")

            val context = instance.getField(
                douyin.commentImageSaveDownloadListener.listenerProviderParam()
            )?.getField<Context>(
                douyin.listenerProviderParam.context()
            ) ?: run {
                YLog.error("$TAG: Context from download listener is null")
                return@intercept proceed()
            }

            val targetFileName = "audio_${
                (dlUrl + System.currentTimeMillis().toString()).md5Hex()
            }${ftypeInfo.dotExtensions?.firstOrNull() ?: ".mp3"}".also {
                if (verbose) {
                    YLog.debug("$TAG: audio file name: $it")
                }
            }
            val targetUri = douyin.ugFileUtils.selfClass?.invokeStaticMethod<Uri>(
                douyin.ugFileUtils.getAudioUri(),
                context,
                targetFileName,
                ftypeInfo.mimeType,
                "Music/douyin/audio",
                instance.getField(
                    douyin.commentImageSaveDownloadListener.listenerProviderParam()
                )?.getField(
                    douyin.listenerProviderParam.cert()
                )
            )?.takeIf {
                it != Uri.EMPTY
            } ?: run {
                YLog.error("$TAG: audio uri is null or empty")
                return@intercept proceed()
            }

            val copyRet = runCatching {
                context.contentResolver.openOutputStream(targetUri)?.use { outputStream ->
                    FileInputStream(sourcePath).use { inputStream ->
                        inputStream.copyTo(outputStream)
                    }
                }
                true
            }.onFailure {
                YLog.error("$TAG: failed to copy audio file to media store", it)
            }.getOrElse {
                return@intercept proceed()
            }

            instance.invokeMethodOnly(
                douyin.commentImageSaveDownloadListener.notifyResult(),
                context,
                copyRet
            )

            // short-circuits the remaining chain and the original method, returning null to the caller
            null
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to save downloaded audio to media store", throwable)
            }
        }
    }

    private fun injectAudioUrl(comment: Any, audioUrls: List<String>): Boolean {
        val existingImageUrlList = comment.getField<List<*>>(
            douyin.comment.imageList()
        )
        val imageUrlList = if (existingImageUrlList.isNullOrEmpty()) {
            val newImageUrlList = listOf(
                douyin.commentImageStruct.selfClass?.createInstance()
            )
            comment.setField(
                douyin.comment.imageList(),
                newImageUrlList
            )
            newImageUrlList
        } else {
            existingImageUrlList
        }

        val existingImageUrlModel = imageUrlList.first()?.getField(
            douyin.commentImageStruct.downloadUrl()
        )
        val imageUrlModel = if (existingImageUrlModel == null) {
            val newImageUrlModel = douyin.urlModel.selfClass?.createInstance()
            imageUrlList.first()?.setField(
                douyin.commentImageStruct.downloadUrl(),
                newImageUrlModel
            )
            newImageUrlModel
        } else {
            existingImageUrlModel
        } ?: return false

        imageUrlModel.setField(
            douyin.urlModel.urlList(),
            audioUrls
        )

        return true
    }
}

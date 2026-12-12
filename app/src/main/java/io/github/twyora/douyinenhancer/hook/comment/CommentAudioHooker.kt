package io.github.twyora.douyinenhancer.hook.comment

import android.content.Context
import android.net.Uri
import com.highcapable.kavaref.extension.createInstance
import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinPackage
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
object CommentAudioHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val packageInstance
        get() = DouyinPackage.instance

    private val verbose
        get() = !ConfigManager.module.verboseDisabled.value

    override fun onHook() {
        if (!ConfigManager.save.downloadCommentAudio.value) {
            YLog.info("$TAG: download comment audio is disabled, skipping hook")
            return
        }

        HookTransaction.begin {
            install {
                runCatching {
                    requireNotNull(
                        installForceSaveImageVisibleHook()
                    )
                }
            }
            install {
                runCatching {
                    requireNotNull(
                        installAddSaveImageToWhiteListHook()
                    )
                }
            }
            install {
                runCatching {
                    requireNotNull(
                        installInjectAudioUrlOnSaveClickHook()
                    )
                }
            }
            install {
                runCatching {
                    requireNotNull(
                        installSaveDownloadedAudioHook()
                    )
                }
            }
        }.onFailure { throwable ->
            YLog.error("$TAG: failed to install comment audio hooks", throwable)
        }
    }

    private fun installForceSaveImageVisibleHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        // if the comment contains audio, show the save image button
        return packageInstance.saveImageActionItem.selfClass?.resolveMethod(
            packageInstance.saveImageActionItem.isVisible()
        )?.intercept {
            val visible = proceed<Boolean>()
            if (visible == true) {
                return@intercept visible
            }

            // if the comment contains audio, show the save image button
            val commentAudio = instance.getField(
                packageInstance.commentLongPressItemModel.commentActionParams()
            )?.getField(
                packageInstance.commentActionParams.comment()
            )?.getField(
                packageInstance.comment.commentAudio()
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
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to make save image button visible for audio", throwable)
            }
        }
    }

    private fun installAddSaveImageToWhiteListHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.commentLongPressWhiteListProvider.selfClass?.resolveMethod(
            packageInstance.commentLongPressWhiteListProvider.buildWhiteList()
        )?.intercept {
            @Suppress("UNCHECKED_CAST")
            val whiteList = proceed<MutableSet<String>>() ?: run {
                YLog.error("$TAG: white list is null")
                return@intercept null
            }
            if (whiteList.contains("save_image")) {
                return@intercept whiteList
            }

            args.firstOrNull {
                packageInstance.commentActionParams.selfClass?.isInstance(it) == true
            }?.getField(
                packageInstance.commentActionParams.comment()
            )?.getField(
                packageInstance.comment.commentAudio()
            )?.also {
                if (verbose) {
                    YLog.debug("$TAG: comment contains audio, added \"save_image\" to white list")
                }
            }?.let {
                whiteList.add("save_image")
            }

            whiteList
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to add \"save_image\" to white list", throwable)
            }
        }
    }

    private fun installInjectAudioUrlOnSaveClickHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.saveImageActionItem.selfClass?.resolveMethod(
            packageInstance.saveImageActionItem.onClick()
        )?.intercept {
            val comment = instance.getField(
                packageInstance.commentLongPressItemModel.commentActionParams()
            )?.getField(
                packageInstance.commentActionParams.comment()
            ) ?: run {
                YLog.error("$TAG: comment from save image action item is null")
                return@intercept proceed()
            }

            val commentAudioContent = comment.getField(
                packageInstance.comment.commentAudio()
            )?.getField<String>(
                packageInstance.commentAudioStruct.content()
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
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to inject audio URLs into save image download pipeline", throwable)
            }
        }
    }

    private fun installSaveDownloadedAudioHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.commentImageSaveDownloadListener.selfClass?.resolveMethod(
            packageInstance.commentImageSaveDownloadListener.onSuccessed()
        )?.intercept {
            val downloadInfo = args.firstOrNull {
                packageInstance.downloadInfo.selfClass?.isInstance(it) == true
            } ?: run {
                YLog.error("$TAG: downloadInfo not found in argument list")
                return@intercept proceed()
            }

            val sourcePath = downloadInfo.invokeMethod<String>(
                packageInstance.downloadInfo.getTargetFilePath()
            ) ?: run {
                YLog.error("$TAG: downloaded audio file path is null")
                return@intercept proceed()
            }
            val ftypeInfo = MimeTypeDetector.default.detect(sourcePath).getOrThrow()

            val dlUrl = downloadInfo.getField<String>(
                packageInstance.downloadInfo.url()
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
                packageInstance.commentImageSaveDownloadListener.listenerProviderParam()
            )?.getField<Context>(
                packageInstance.listenerProviderParam.context()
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
            val targetUri = packageInstance.ugFileUtils.selfClass?.invokeStaticMethod<Uri>(
                packageInstance.ugFileUtils.getAudioUri(),
                context,
                targetFileName,
                ftypeInfo.mimeType,
                "Music/douyin/audio",
                instance.getField(
                    packageInstance.commentImageSaveDownloadListener.listenerProviderParam()
                )?.getField(
                    packageInstance.listenerProviderParam.cert()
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
                packageInstance.commentImageSaveDownloadListener.notifyResult(),
                context,
                copyRet
            )

            // short-circuits the remaining chain and the original method, returning null to the caller
            null
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to save downloaded audio to media store", throwable)
            }
        }
    }

    private fun injectAudioUrl(comment: Any, audioUrls: List<String>): Boolean {
        val existingImageUrlList = comment.getField<List<*>>(
            packageInstance.comment.imageList()
        )
        val imageUrlList = if (existingImageUrlList.isNullOrEmpty()) {
            val newImageUrlList = listOf(
                packageInstance.commentImageStruct.selfClass?.createInstance()
            )
            comment.setField(
                packageInstance.comment.imageList(),
                newImageUrlList
            )
            newImageUrlList
        } else {
            existingImageUrlList
        }

        val existingImageUrlModel = imageUrlList.first()?.getField(
            packageInstance.commentImageStruct.downloadUrl()
        )
        val imageUrlModel = if (existingImageUrlModel == null) {
            val newImageUrlModel = packageInstance.urlModel.selfClass?.createInstance()
            imageUrlList.first()?.setField(
                packageInstance.commentImageStruct.downloadUrl(),
                newImageUrlModel
            )
            newImageUrlModel
        } else {
            existingImageUrlModel
        } ?: return false

        imageUrlModel.setField(
            packageInstance.urlModel.urlList(),
            audioUrls
        )

        return true
    }
}
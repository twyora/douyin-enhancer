package io.github.twyora.douyinenhancer.hook.feed

import android.graphics.Bitmap
import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinPackage
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.Reflect.getField
import io.github.twyora.douyinenhancer.utils.Reflect.invokeMethod
import io.github.twyora.douyinenhancer.utils.Reflect.invokeMethodOrNull
import io.github.twyora.douyinenhancer.utils.Reflect.invokeStaticMethod
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod
import io.github.twyora.douyinenhancer.utils.Reflect.setField
import io.github.twyora.douyinenhancer.utils.file.MimeTypeDetector
import java.io.File
import java.io.FileInputStream
import org.apache.commons.collections4.queue.CircularFifoQueue

@HookOnMainProcess
object FeedMultiImageHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val packageInstance
        get() = DouyinPackage.instance

    private val verbose
        get() = !ConfigManager.module.verboseDisabled.value

    private val seenAwemeIds = CircularFifoQueue<String>(5)

    override fun onHook() {
        if (!ConfigManager.save.feedMultiImageRemoveWatermark.value) {
            YLog.info("$TAG: remove watermark is disabled, skipping hook")
            return
        }

        installInjectPlayUrlIntoImageDownloadHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install inject play URL into image download hook", throwable)
        }

        installConvertVvicImageToPngHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install convert vvic image to png hook", throwable)
        }

        installConvertSingleVvicImageToMp4Hook().onFailure { throwable ->
            YLog.error("$TAG: failed to install convert single vvic image to mp4 hook", throwable)
        }
        installConvertMultiVvicImagesToMp4Hook().onFailure { throwable ->
            YLog.error("$TAG: failed to install convert multi vvic images to mp4 hook", throwable)
        }
        installDisableSaveImageToVideoLocalWaterMaskHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install disable save-image-to-video local watermark hook", throwable)
        }

        installConvertVvicCoverImageToPngHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install convert vvic cover image to png hook", throwable)
        }
        installDisableVEAddLiveVideoWaterMarkHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install disable ve-add-live-video-water-mark hook", throwable)
        }
    }

    private fun installInjectPlayUrlIntoImageDownloadHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.downloadAction.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.downloadAction.startDownload()
        ).intercept {
            val aweme = instance.getField(
                packageInstance.downloadAction.aweme()
            ) ?: run {
                YLog.error("$TAG: aweme is null in download action")
                return@intercept proceed()
            }
            if (aweme.invokeMethod<Boolean>(
                    packageInstance.aweme.isMultiImage()
                ) == false
            ) {
                return@intercept proceed()
            }

            // skip if this post was already processed
            aweme.invokeMethodOrNull<String>(
                packageInstance.aweme.getAid()
            )?.let {
                if (seenAwemeIds.contains(it)) {
                    return@intercept proceed()
                }
                seenAwemeIds.add(it)
            }

            val awemeImages = aweme.getField<List<*>>(
                packageInstance.aweme.images()
            ).takeIf {
                !it.isNullOrEmpty()
            } ?: run {
                YLog.error("$TAG: aweme.images is null or empty")
                return@intercept proceed()
            }

            awemeImages.forEach { imageStruct ->
                if (imageStruct == null) {
                    return@forEach
                }

                // use the play URL as the image download URL
                imageStruct.getField<List<*>>(
                    packageInstance.imageUrlStruct.urlList()
                ).takeIf {
                    !it.isNullOrEmpty()
                }?.let {
                    imageStruct.setField(
                        packageInstance.imageUrlStruct.downloadUrlList(),
                        it
                    )
                } ?: run {
                    YLog.warn("$TAG: image has no play URL")
                }

                // also replace the video's download URL when the post has a video
                imageStruct.getField(
                    packageInstance.imageUrlStruct.video()
                )?.let { video ->
                    video.invokeMethod(
                        packageInstance.video.getPlayAddr()
                    )?.let { playAddr ->
                        video.setField(
                            packageInstance.video.downloadAddr(),
                            playAddr
                        )
                        if (verbose) {
                            YLog.debug("$TAG: play URL used as video download address")
                        }
                    }?.also {
                        video.setField(
                            packageInstance.video.hasWaterMark(),
                            false
                        )
                        video.setField(
                            packageInstance.video.hasSuffixWaterMark(),
                            false
                        )
                    }
                }
            }
            proceed()
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to inject play URL into image download", throwable)
            }
        }
    }

    private fun installDisableSaveImageToVideoLocalWaterMaskHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.abTestServiceImpl.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.abTestServiceImpl.enableSaveImageToVideoLocalWaterMask()
        ).intercept {
            if (verbose) {
                YLog.debug("$TAG: disabling local watermark for save-image-to-video")
            }
            false
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to disable save-image-to-video local watermark", throwable)
            }
        }
    }

    private fun installConvertVvicCoverImageToPngHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.downloadLivePhotoExecutor.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.downloadLivePhotoExecutor.encodeLivePhoto()
        ).intercept {
            val downloadTask = args.firstOrNull {
                packageInstance.absTask.selfClass?.isInstance(it) == true
            } ?: run {
                YLog.error("$TAG: download task not found in argument list")
                return@intercept proceed()
            }

            val vvicImagePathList = downloadTask.invokeMethod<List<String?>>(
                packageInstance.absTask.getTargetFilePaths()
            )?.filterNotNull()?.filter {
                it.isNotBlank() && File(it).exists() &&
                    MimeTypeDetector.default.detect(it).getOrThrow().mimeType == "image/vvic"
            }

            if (verbose) {
                YLog.debug("$TAG: vvic image path list: $vvicImagePathList")
            }

            vvicImagePathList?.forEach {
                if (!overwriteVvicWithPng(it)) {
                    YLog.error("$TAG: failed to convert vvic cover image to png: $it")
                }
            }
            proceed()
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to convert vvic cover image to png", throwable)
            }
        }
    }

    private fun installDisableVEAddLiveVideoWaterMarkHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.abTestServiceImpl.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.abTestServiceImpl.enableVEAddLiveVideoWaterMark()
        ).intercept {
            if (verbose) {
                YLog.debug("$TAG: disabling watermark for live video")
            }
            false
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to disable ve-add-live-video-water-mark", throwable)
            }
        }
    }

    private fun installConvertVvicImageToPngHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.downLoadExecutor.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.downLoadExecutor.execute()
        ).intercept {
            val downloadTask = args.firstOrNull {
                packageInstance.absTask.selfClass?.isInstance(it) == true
            } ?: run {
                YLog.error("$TAG: download task not found in argument list")
                return@intercept proceed()
            }

            val imageFilePath = downloadTask.invokeMethod<List<String?>>(
                packageInstance.absTask.getTargetFilePaths()
            )?.filterNotNull()?.filter {
                it.isNotBlank() && File(it).exists() &&
                    MimeTypeDetector.default.detect(it).getOrThrow().mimeType == "image/vvic"
            } ?: run {
                YLog.error("$TAG: image file path is null when downloading image")
                return@intercept proceed()
            }

            imageFilePath.forEach {
                if (!overwriteVvicWithPng(it)) {
                    YLog.error("$TAG: failed to convert vvic image to png when downloading image: $it")
                }
            }
            proceed()
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to convert vvic image to png", throwable)
            }
        }
    }

    private fun installConvertSingleVvicImageToMp4Hook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.storyServiceImpl.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.storyServiceImpl.convertImgToMp4()
        ).intercept {
            val imagePath = args[2] as? String ?: run {
                YLog.error("$TAG: ${args[2]?.javaClass?.name} is not String")
                return@intercept proceed()
            }
            val vvicImagePath = imagePath.takeIf {
                it.isNotBlank() && File(it).exists() &&
                    MimeTypeDetector.default.detect(it).getOrThrow().mimeType == "image/vvic"
            }
            if (vvicImagePath == null) {
                return@intercept proceed()
            } else if (verbose) {
                YLog.debug("$TAG: vvic image path: $vvicImagePath")
            }

            if (!overwriteVvicWithPng(vvicImagePath)) {
                YLog.error("$TAG: failed to convert single vvic image to png in mp4 composer: $vvicImagePath")
            }
            proceed()
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to convert single vvic image to png in mp4 composer", throwable)
            }
        }
    }

    private fun installConvertMultiVvicImagesToMp4Hook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.storyServiceImpl.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.storyServiceImpl.convertSingleLivePhotoToMp4UseMusicUrl()
        ).intercept {
            @Suppress("UNCHECKED_CAST")
            val imagePathList = args[2] as? List<List<String?>> ?: run {
                YLog.error("$TAG: image path list is null")
                return@intercept proceed()
            }
            val vvicImagePathList = imagePathList.flatten().filterNotNull().filter {
                it.isNotBlank() && File(it).exists() &&
                    MimeTypeDetector.default.detect(it).getOrThrow().mimeType == "image/vvic"
            }

            if (verbose) {
                YLog.debug("$TAG: vvic image path list: $vvicImagePathList")
            }

            vvicImagePathList.forEach {
                if (!overwriteVvicWithPng(it)) {
                    YLog.error("$TAG: failed to convert multi vvic images to png in mp4 composer: $it")
                }
            }
            proceed()
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to convert multi vvic images to png in mp4 composer", throwable)
            }
        }
    }

    private fun overwriteVvicWithPng(imageFilePath: String): Boolean {
        val imageFile = File(imageFilePath)
        if (!imageFile.exists()) {
            YLog.error("$TAG: failed to overwrite vvic image, source file does not exist: ${imageFile.absolutePath}")
            return false
        }
        if (verbose) {
            YLog.debug("$TAG: image file absolute path: ${imageFile.absolutePath}")
        }

        val fvvicInfo = MimeTypeDetector.default.detect(imageFile).getOrThrow()
        if (fvvicInfo.mimeType != "image/vvic") {
            if (verbose) {
                YLog.debug("$TAG: image is not in vvic format (got ${fvvicInfo.mimeType}), skipping")
            }
            return true
        }

        val imageBytes = runCatching {
            FileInputStream(imageFile).use { it.readBytes() }
        }.getOrElse {
            YLog.error("$TAG: failed to read vvic image for png conversion: ${imageFile.absolutePath}", it)
            return false
        }

        val bitmap = packageInstance.heif.selfClass?.invokeStaticMethod(
            packageInstance.heif.toRgba(),
            /* vvicBytes = */
            imageBytes,
            /* ttheifOpt = */
            true,
            /* length = */
            imageBytes.size,
            /* vvicDecOpt = */
            true,
            /* vvicOptMode = */
            0,
            /* heicUseWpp = */
            true,
            /* heicDecodeThreads = */
            1,
            /* vvicUseWpp = */
            true,
            /* vvicDecodeThreads = */
            1,
            /* sampleSize = */
            1,
            /* cropLeft = */
            -1,
            /* cropTop = */
            -1,
            /* cropHeight = */
            -1,
            /* cropWidth = */
            -1,
            /* fixVvicDecode = */
            true
        )?.invokeMethod(
            packageInstance.heifData.newBitmap(),
            null,
            Bitmap.Config.ARGB_8888
        )?.invokeMethod<Bitmap>(
            packageInstance.closeableReference.get()
        )
        if (bitmap == null) {
            YLog.error("$TAG: failed to decode vvic image to bitmap: ${imageFile.absolutePath}")
            return false
        }

        val pngFile = imageFile.resolveSibling("${imageFile.nameWithoutExtension}.png")
        try {
            runCatching {
                pngFile.outputStream().use { out ->
                    require(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        "failed to compress vvic image to png"
                    }
                }
                imageFile.writeBytes(pngFile.readBytes())
            }.onFailure {
                YLog.error("$TAG: failed to overwrite vvic image with png: ${imageFile.absolutePath}", it)
                return false
            }
            if (verbose) {
                YLog.debug("$TAG: converted vvic image to png: ${imageFile.absolutePath}")
            }
            return true
        } finally {
            bitmap.recycle()
            pngFile.delete()
        }
    }
}

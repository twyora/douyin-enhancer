package io.github.twyora.douyinenhancer.hook.feed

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
import io.github.twyora.douyinenhancer.utils.Reflect.getStaticField
import io.github.twyora.douyinenhancer.utils.Reflect.invokeMethod
import io.github.twyora.douyinenhancer.utils.Reflect.invokeStaticMethod
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod
import io.github.twyora.douyinenhancer.utils.Reflect.setField
import io.github.twyora.douyinenhancer.utils.Reflect.setFieldQuietly

@HookOnMainProcess
object FeedDownloadHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val packageInstance
        get() = DouyinPackage.instance

    private val verbose
        get() = !ConfigManager.module.verboseDisabled.value

    override fun onHook() {
        if (!ConfigManager.save.feedDownloadBypass.value) {
            YLog.info("$TAG: bypass feed download is disabled, skipping hook")
            return
        }

        HookTransaction.begin {
            install {
                runCatching {
                    requireNotNull(
                        installForceActionStatusNormalHook()
                    )
                }
            }
            install {
                runCatching {
                    requireNotNull(
                        installOverrideAwemeDownloadStatusHook()
                    )
                }
            }
            install {
                runCatching {
                    requireNotNull(
                        installOverridePrivacyVideoDownloadStatusHook()
                    )
                }
            }
        }.onFailure { throwable ->
            YLog.error("$TAG: failed to install feed download hooks", throwable)
        }
    }

    private fun installForceActionStatusNormalHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.absPermissionChecker.selfClass?.resolveMethod(
            packageInstance.absPermissionChecker.getActionCheckResult()
        )?.intercept {
            val actionCheckResult = proceed() ?: run {
                YLog.warn(
                    "$TAG: action permission check result is null"
                )
                return@intercept null
            }
            val actionStatus = actionCheckResult.getField(
                packageInstance.actionCheckResult.actionStatus()
            ) ?: run {
                YLog.warn("$TAG: action status is null")
                return@intercept actionCheckResult
            }

            val normalStatus = packageInstance.actionStatus.selfClass?.getStaticField(
                packageInstance.actionStatus.normal()
            )

            if (actionStatus != normalStatus) {
                if (verbose) {
                    YLog.debug("$TAG: forcing action status from $actionStatus to $normalStatus to allow download")
                }
                actionCheckResult.setField(
                    packageInstance.actionCheckResult.actionStatus(),
                    normalStatus
                )
            }
            actionCheckResult
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to force feed download status to normal", throwable)
            }
        }
    }

    private fun installOverrideAwemeDownloadStatusHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.galleryShareHelper.selfClass?.resolveMethod(
            packageInstance.galleryShareHelper.startDownload()
        )?.intercept {
            val aweme = args.firstOrNull {
                packageInstance.aweme.selfClass?.isInstance(it) == true
            } ?: run {
                YLog.error("$TAG: aweme not found in argument list")
                return@intercept proceed()
            }
            val downloadStatus = aweme.invokeMethod<Int>(
                packageInstance.aweme.getDownloadStatus()
            )?.also {
                if (verbose) {
                    YLog.debug("$TAG: aweme download status: $it")
                }
            }

            if (downloadStatus != 0) {
                if (verbose) {
                    YLog.debug("$TAG: resetting aweme download status from $downloadStatus to 0 to allow download")
                }
                aweme.getField(
                    packageInstance.aweme.status()
                )?.setField(
                    packageInstance.awemeStatus.downloadStatus(),
                    0
                )
            }
            proceed()
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to reset aweme download status", throwable)
            }
        }
    }

    private fun installOverridePrivacyVideoDownloadStatusHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.sharePrivacyVideoApi.selfClass?.resolveMethod(
            packageInstance.sharePrivacyVideoApi.getDownloadStatus()
        )?.intercept {
            val itemId = args.firstNotNullOfOrNull {
                it as? String
            }
            if (verbose) {
                YLog.debug("$TAG: privacy video download status query aweme id: $itemId")
            }

            val response = packageInstance.sharePrivacyVideoApi.privacyVideoResponse.selfClass?.createInstance()?.apply {
                setFieldQuietly(
                    packageInstance.sharePrivacyVideoApi.privacyVideoResponse.msg(),
                    ""
                )
                setFieldQuietly(
                    packageInstance.sharePrivacyVideoApi.privacyVideoResponse.status(),
                    0
                )
            } ?: run {
                YLog.error("$TAG: failed to build the allowed-download response")
                return@intercept proceed()
            }

            packageInstance.rxObservable.selfClass?.invokeStaticMethod(
                packageInstance.rxObservable.just(),
                response
            ) ?: run {
                YLog.error("$TAG: wrapped allowed-download response is null")
                return@intercept proceed()
            }
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to bypass privacy video download status check", throwable)
            }
        }
    }
}
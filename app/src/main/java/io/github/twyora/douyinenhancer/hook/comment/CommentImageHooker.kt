package io.github.twyora.douyinenhancer.hook.comment

import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinPackage
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.Reflect.getField
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod

@HookOnMainProcess
object CommentImageHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val packageInstance
        get() = DouyinPackage.instance

    private val verbose
        get() = !ConfigManager.module.verboseDisabled.value

    override fun onHook() {
        if (!ConfigManager.save.purifyCommentImage.value) {
            YLog.info("$TAG: purify comment image disabled, skipping hook")
            return
        }

        installOverrideDownloadUrlHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install override download url hook", throwable)
        }
    }

    private fun installOverrideDownloadUrlHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.commentImageStruct.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.commentImageStruct.getDownloadUrl()
        ).intercept {
            val originUrl = instance.getField(
                packageInstance.commentImageStruct.originUrl()
            )?.also {
                if (verbose) {
                    YLog.debug("$TAG: origin url present, override download url with origin url")
                }
            }

            originUrl ?: proceed()
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to override download url with origin url", throwable)
            }
        }
    }
}

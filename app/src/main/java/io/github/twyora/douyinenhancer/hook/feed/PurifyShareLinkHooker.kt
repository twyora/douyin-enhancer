package io.github.twyora.douyinenhancer.hook.feed

import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinPackage
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod
import io.github.twyora.douyinenhancer.utils.Reflect.setField

/**
 * This hook purifies the copied feed share link.
 */
@HookOnMainProcess
object PurifyShareLinkHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val packageInstance
        get() = DouyinPackage.instance

    override fun onHook() {
        if (!ConfigManager.feed.purifyShareLink.value) {
            YLog.info("$TAG: purify share link is disabled, skipping hook")
            return
        }

        installPurifyShareLinkHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install purify share link hook", throwable)
        }
    }

    private fun installPurifyShareLinkHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.shareLinkHelper.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.shareLinkHelper.copyLink()
        ).intercept {
            val config = args.firstOrNull {
                packageInstance.shareLinkConfig.selfClass?.isInstance(it) == true
            } ?: run {
                YLog.error("$TAG: share link config not found in argument list")
                return@intercept proceed()
            }

            YLog.info("$TAG: purifying share link")
            // Keep the copied text limited to the link itself.
            config.setField(
                packageInstance.shareLinkConfig.tips(),
                "%s"
            )
            config.setField(
                packageInstance.shareLinkConfig.tail(),
                ""
            )

            proceed()
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to purify share link", throwable)
            }
        }
    }
}

package io.github.twyora.douyinenhancer.hook.feed

import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinPackage
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethodOrNull

/**
 * NOTE: This hook is intended to trigger when aweme becomes invalid,
 *   preventing it from being removed from the recommended feed.
 *  Its activation is non-deterministic, so it has not been reliably validated.
 */
@HookOnMainProcess
object AwemeRetentionHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val packageInstance
        get() = DouyinPackage.instance

    override fun onHook() {
        if (!ConfigManager.feed.preserveAwemeRevision.value) {
            YLog.info("$TAG: block aweme revise is disabled, skipping hook")
            return
        }

        installBlockAwemeReviseHook()
    }

    private fun installBlockAwemeReviseHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        // Prevents ktlint from collapsing this function into an expression;
        //  hold this rewrite until I figure out ktlint’s behavior
        return packageInstance.combineReviseStrategyFactory.selfClass?.resolveMethodOrNull(
            packageInstance.combineReviseStrategyFactory.getStrategy()
        )?.intercept {
            val action = args.last {
                it is Int
            } as Int

            if (action == DouyinPackage.CombineReviseStrategyFactoryModule.ACTION_REVISE_ITEM) {
                YLog.info("$TAG: blocked aweme revise strategy")
                // No matching strategy applies to the host, leaving this aweme undeleted.
                null
            } else {
                proceed()
            }
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to intercept aweme revise strategy", throwable)
            }
        }
    }
}

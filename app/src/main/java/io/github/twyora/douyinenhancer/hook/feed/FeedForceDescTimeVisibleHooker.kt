package io.github.twyora.douyinenhancer.hook.feed

import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinPackage
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod

/**
 * This hook keeps description time visible in the feed.
 */
@HookOnMainProcess
object FeedForceDescTimeVisibleHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val packageInstance
        get() = DouyinPackage.instance

    override fun onHook() {
        if (!ConfigManager.feed.forceDescTimeVisible.value) {
            YLog.info("$TAG: force description time visible is disabled, skipping hook")
            return
        }

        installForceDescTimeVisibleHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install force description time visible hook", throwable)
        }
    }

    private fun installForceDescTimeVisibleHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.feedBellowDescTimeComponentRegister.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.feedBellowDescTimeComponentRegister.shouldBind()
        ).intercept {
            val visible = proceed<Boolean>()

            if (visible != true) {
                YLog.info("$TAG: forcing description time component visible")
                true
            } else {
                visible
            }
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to force description time visibility", throwable)
            }
        }
    }
}

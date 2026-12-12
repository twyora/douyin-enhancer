package io.github.twyora.douyinenhancer.hook.feed

import android.view.View
import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinPackage
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod

/**
 * This hook keeps the progress seek bar visible in the feed.
 */
@HookOnMainProcess
object FeedForceProgressSeekBarVisibleHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val packageInstance
        get() = DouyinPackage.instance

    override fun onHook() {
        if (!ConfigManager.feed.forceProgressSeekBarVisible.value) {
            YLog.info("$TAG: force progress seek bar visible is disabled, skipping hook")
            return
        }

        installForceProgressSeekBarVisibleHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install force progress seek bar visible hook", throwable)
        }
    }

    private fun installForceProgressSeekBarVisibleHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            packageInstance.proSeekBarStateContextImpl.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            packageInstance.proSeekBarStateContextImpl.setVisibility()
        ).intercept {
            val visibilityIndex = args.indexOfFirst {
                it is Int
            }.takeIf {
                it >= 0
            }
            if (visibilityIndex == null) {
                YLog.error("$TAG: visibility argument not found in argument list")
                return@intercept proceed()
            }

            val visibility = arg<Int>(visibilityIndex)

            if (visibility != View.VISIBLE) {
                YLog.info("$TAG: forcing seek bar visibility to visible")
                proceed(
                    args.toTypedArray().apply {
                        set(visibilityIndex, View.VISIBLE)
                    }
                )
            } else {
                proceed()
            }
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to force progress seek bar visibility", throwable)
            }
        }
    }
}

package io.github.twyora.douyinenhancer.hook.ui

import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinPackage
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.HookTransaction
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod

@HookOnMainProcess
object FeedHideFollowButtonHooker : YukiBaseHooker() {
    private val TAG = this::class.simpleName

    private val packageInstance
        get() = DouyinPackage.instance

    private val verbose
        get() = !ConfigManager.module.verboseDisabled.value

    override fun onHook() {
        if (!ConfigManager.ui.hideFollowButton.value) {
            YLog.info("$TAG: follow button hiding disabled, skipping hook")
            return
        }

        HookTransaction.begin {
            install {
                runCatching {
                    requireNotNull(
                        installHideFollowButtonHook()
                    )
                }
            }
            install {
                runCatching {
                    requireNotNull(
                        installBlockFollowHook()
                    )
                }
            }
        }.onFailure { throwable ->
            YLog.error("$TAG: failed to install hide follow button hooks", throwable)
        }
    }

    private fun installHideFollowButtonHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        return packageInstance.feedAvatarPresenter.selfClass?.resolveMethod(
            packageInstance.feedAvatarPresenter.updateFollowView()
        )?.intercept {
            val followStatusIndex = args.indexOfFirst {
                it is Int
            }.takeIf {
                it >= 0
            } ?: run {
                YLog.error("$TAG: follow status not found in argument list")
                return@intercept proceed()
            }

            val followStatus = arg<Int>(followStatusIndex)

            if (followStatus == DouyinPackage.UserModule.FOLLOW_STATUS_UNFOLLOWED) {
                if (verbose) {
                    YLog.debug("$TAG: forcing unfollowed status to ${DouyinPackage.UserModule.FOLLOW_STATUS_FOLLOWING}")
                }
                proceed(
                    args.toTypedArray().apply {
                        set(followStatusIndex, DouyinPackage.UserModule.FOLLOW_STATUS_FOLLOWING)
                    }
                )
            } else {
                proceed()
            }
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to hide follow button", throwable)
            }
        }
    }

    private fun installBlockFollowHook(): YukiHookCreator.MemberHooker<*>.Handle? {
        // Fix #242: Tapping the hidden follow area still triggers follow.
        return packageInstance.feedAvatarPresenter.selfClass?.resolveMethod(
            packageInstance.feedAvatarPresenter.performFollow()
        )?.intercept {
            if (verbose) {
                val source = args.firstNotNullOfOrNull {
                    it as? String
                }
                YLog.debug("$TAG: blocking follow action from $source")
            }
            false
        }?.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to block follow action", throwable)
            }
        }
    }
}
package io.github.twyora.douyinenhancer.hook.ui

import com.highcapable.yukihookapi.extension.kavaref.intercept
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.twyora.douyinenhancer.config.ConfigManager
import io.github.twyora.douyinenhancer.hook.DouyinBaseHooker
import io.github.twyora.douyinenhancer.hook.HookOnMainProcess
import io.github.twyora.douyinenhancer.utils.Reflect.getStaticFieldOrNull
import io.github.twyora.douyinenhancer.utils.Reflect.resolveMethod

@HookOnMainProcess
object FeedComponentHooker : DouyinBaseHooker() {
    private val TAG = this::class.simpleName

    private val blockComponentItems by lazy {
        val config = ConfigManager.playbackComponentBlock
        listOf(
            config.musicCoverBlock.value to douyin.fluxComponentId.musicCoverBlock(),
            config.musicListenCover.value to douyin.fluxComponentId.musicListenCover(),
            config.digg.value to douyin.fluxComponentId.digg(),
            config.title.value to douyin.fluxComponentId.title(),
            config.musicCover.value to douyin.fluxComponentId.musicCover(),
            config.generalLabel.value to douyin.fluxComponentId.generalLabel(),
            config.feedLabelContainer.value to douyin.fluxComponentId.feedLabelContainer(),
            config.musicTitle.value to douyin.fluxComponentId.musicTitle(),
            config.story25DiverseDigg.value to douyin.fluxComponentId.story25DiverseDigg(),
            config.ecomStore.value to douyin.fluxComponentId.ecomStore(),
            config.buttonImQuickShare.value to douyin.fluxComponentId.buttonImQuickShare(),
            config.buttonFeedImShareGuideV2.value to douyin.fluxComponentId.buttonFeedImShareGuideV2(),
            config.buttonForceFeedImShareGuide.value to douyin.fluxComponentId.buttonForceFeedImShareGuide(),
            config.socialNewCommentGuideBubble.value to douyin.fluxComponentId.socialNewCommentGuideBubble(),
            config.commentBottomAnimation.value to douyin.fluxComponentId.commentBottomAnimation(),
            config.nearbyIdentityTag.value to douyin.fluxComponentId.nearbyIdentityTag(),
            config.livePhotoTag.value to douyin.fluxComponentId.livePhotoTag(),
            config.photosTag.value to douyin.fluxComponentId.photosTag(),
            config.story24Tag.value to douyin.fluxComponentId.story24Tag(),
            config.socialNewStyleStoryTag.value to douyin.fluxComponentId.socialNewStyleStoryTag(),
            config.longVideoHighlightTag.value to douyin.fluxComponentId.longVideoHighlightTag(),
            config.danmakuVertical.value to douyin.fluxComponentId.danmakuVertical(),
            config.avatar.value to douyin.fluxComponentId.avatar(),
            config.nickname.value to douyin.fluxComponentId.nickname(),
            config.postTime.value to douyin.fluxComponentId.postTime(),
            config.bellowDescTime.value to douyin.fluxComponentId.bellowDescTime(),
            config.comment.value to douyin.fluxComponentId.comment(),
            config.reply.value to douyin.fluxComponentId.reply(),
            config.share.value to douyin.fluxComponentId.share(),
            config.collect.value to douyin.fluxComponentId.collect(),
            config.anchorFramework.value to douyin.fluxComponentId.anchorFramework(),
            config.bottomBarCommon.value to douyin.fluxComponentId.bottomBarCommon(),
            config.commonButton.value to douyin.fluxComponentId.commonButton(),
            config.sticker.value to douyin.fluxComponentId.sticker(),
            config.aiSearch.value to douyin.fluxComponentId.aiSearch(),
            config.c2Feed.value to douyin.fluxComponentId.c2Feed(),
            config.flow.value to douyin.fluxComponentId.flow(),
            config.nearbyHotComment.value to douyin.fluxComponentId.nearbyHotComment(),
            config.buttonUnfollowFamiliar.value to douyin.fluxComponentId.buttonUnfollowFamiliar(),
            config.buttonUnfollowFamiliarRec.value to douyin.fluxComponentId.buttonUnfollowFamiliarRec(),
            config.coCreatorAuthor.value to douyin.fluxComponentId.coCreatorAuthor(),
            config.chapterTag.value to douyin.fluxComponentId.chapterTag(),
            config.ecomTagFriend.value to douyin.fluxComponentId.ecomTagFriend(),
            config.socialNewStylePostTimeBottom.value to douyin.fluxComponentId.socialNewStylePostTimeBottom(),
            config.socialNewStyleMusicBelow.value to douyin.fluxComponentId.socialNewStyleMusicBelow(),
            config.chapterDetail.value to douyin.fluxComponentId.chapterDetail(),
            config.titleTagContainer.value to douyin.fluxComponentId.titleTagContainer(),
            config.rightMenuLl.value to douyin.fluxComponentId.rightMenuLl(),
            config.musicMuteCover.value to douyin.fluxComponentId.musicMuteCover(),
            config.jxLeftBottomLongVideoPlusTitleTag.value to douyin.fluxComponentId.jxLeftBottomLongVideoPlusTitleTag(),
            config.bottomBarMix.value to douyin.fluxComponentId.bottomBarMix(),
            config.bottomBarNormalSearch.value to douyin.fluxComponentId.bottomBarNormalSearch(),
            config.bottomBarCommonPrioritySearch.value to douyin.fluxComponentId.bottomBarCommonPrioritySearch(),
            config.jxPick.value to douyin.fluxComponentId.jxPick(),
            config.bottomBarContainer.value to douyin.fluxComponentId.bottomBarContainer(),
            config.aiCoCreatorsThree.value to douyin.fluxComponentId.aiCoCreatorsThree(),
            config.aigcCocreateStatusTitle.value to douyin.fluxComponentId.aigcCocreateStatusTitle()
        ).filter {
            it.first
        }.mapNotNull {
            douyin.fluxComponentId.selfClass?.getStaticFieldOrNull(it.second)
        }.toSet()
    }

    override fun onHook() {
        if (!ConfigManager.playbackComponentBlock.mainSwitch.value) {
            YLog.info("$TAG: playback component block is disabled, skipping hook")
            return
        }
        installPlaybackComponentBlockHook().onFailure { throwable ->
            YLog.error("$TAG: failed to install playback component block hook", throwable)
        }
    }

    private fun installPlaybackComponentBlockHook(): Result<YukiHookCreator.MemberHooker<*>.Handle> = runCatching {
        requireNotNull(
            douyin.fluxComponentDataAction.selfClass
        ) {
            "selfClass is null"
        }.resolveMethod(
            douyin.fluxComponentDataAction.getSet()
        ).intercept {
            proceed<MutableSet<*>>()?.apply {
                removeAll(blockComponentItems)
            }
        }.apply {
            onCallbackFailure { _, throwable ->
                YLog.error("$TAG: failed to block playback components", throwable)
            }
        }
    }
}

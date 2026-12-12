package io.github.twyora.douyinenhancer.hook

import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker

abstract class DouyinBaseHooker : YukiBaseHooker() {
    protected val douyin get() = DouyinPackage.instance
}

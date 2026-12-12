package io.github.twyora.douyinenhancer.utils

import com.highcapable.yukihookapi.hook.core.YukiHookCreator

class HookTransaction private constructor() {
    private val installed: MutableList<YukiHookCreator.MemberHooker<*>.Handle> = mutableListOf()
    private var state: Result<Unit> = Result.success(Unit)

    private fun rollback(): List<Throwable> {
        val errors = mutableListOf<Throwable>()

        installed.asReversed().forEach { handle ->
            runCatching {
                handle.remove()
            }.onFailure {
                errors.add(it)
            }
        }
        installed.clear()

        return errors
    }

    fun install(block: () -> Result<YukiHookCreator.MemberHooker<*>.Handle>): Result<YukiHookCreator.MemberHooker<*>.Handle> {
        state.exceptionOrNull()?.let {
            return Result.failure(it)
        }

        val result = block()
        result.apply {
            onFailure {
                state = Result.failure(it)
            }
            onSuccess {
                installed.add(it)
            }
        }

        return result
    }

    companion object {
        fun <T> begin(block: HookTransaction.() -> T): Result<T> {
            val trans = HookTransaction()

            val blockResult = runCatching {
                trans.block()
            }
            val installFailure = trans.state.exceptionOrNull()
            val blockFailure = blockResult.exceptionOrNull()
            val primary = installFailure ?: blockFailure

            return primary?.let { throwable ->
                blockFailure?.takeIf {
                    it != throwable
                }?.let {
                    throwable.addSuppressed(it)
                }
                trans.rollback().forEach {
                    throwable.addSuppressed(it)
                }

                Result.failure(throwable)
            } ?: blockResult
        }
    }
}

package com.github.andreyasadchy.xtra.ui.chat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.view.ViewPropertyAnimator
import android.view.animation.PathInterpolator
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator

/**
 * Lightweight RecyclerView ItemAnimator tuned for live Twitch chat.
 *
 * - Smoothly fades and glides newly inserted messages into place.
 * - Smoothly shifts existing messages upward when the list is not yet full.
 * - Disables change and remove animations to prevent flicker when emotes load
 *   asynchronously or when old messages are trimmed at the chat limit.
 */
class ChatItemAnimator(
    private val slideDistancePx: Float,
) : SimpleItemAnimator() {

    private data class MoveInfo(
        val holder: RecyclerView.ViewHolder,
        val fromX: Int,
        val fromY: Int,
        val toX: Int,
        val toY: Int,
    )

    private val interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val pendingAdditions = mutableListOf<RecyclerView.ViewHolder>()
    private val pendingMoves = mutableListOf<MoveInfo>()
    private val addAnimations = mutableMapOf<RecyclerView.ViewHolder, ViewPropertyAnimator>()
    private val moveAnimations = mutableMapOf<RecyclerView.ViewHolder, ViewPropertyAnimator>()

    init {
        supportsChangeAnimations = false
        addDuration = 170L
        moveDuration = 170L
        removeDuration = 0L
        changeDuration = 0L
    }

    override fun animateAdd(holder: RecyclerView.ViewHolder): Boolean {
        endAnimation(holder)
        holder.itemView.alpha = 0f
        holder.itemView.translationY = slideDistancePx
        pendingAdditions.add(holder)
        return true
    }

    override fun animateRemove(holder: RecyclerView.ViewHolder): Boolean {
        endAnimation(holder)
        dispatchRemoveFinished(holder)
        return false
    }

    override fun animateMove(
        holder: RecyclerView.ViewHolder,
        fromX: Int,
        fromY: Int,
        toX: Int,
        toY: Int,
    ): Boolean {
        val view = holder.itemView
        val startX = fromX + view.translationX.toInt()
        val startY = fromY + view.translationY.toInt()
        endAnimation(holder)
        val deltaX = toX - startX
        val deltaY = toY - startY
        if (deltaX == 0 && deltaY == 0) {
            dispatchMoveFinished(holder)
            return false
        }
        if (deltaX != 0) {
            view.translationX = -deltaX.toFloat()
        }
        if (deltaY != 0) {
            view.translationY = -deltaY.toFloat()
        }
        pendingMoves.add(MoveInfo(holder, startX, startY, toX, toY))
        return true
    }

    override fun animateChange(
        oldHolder: RecyclerView.ViewHolder,
        newHolder: RecyclerView.ViewHolder?,
        fromLeft: Int,
        fromTop: Int,
        toLeft: Int,
        toTop: Int,
    ): Boolean {
        dispatchChangeFinished(oldHolder, true)
        if (newHolder != null && newHolder !== oldHolder) {
            dispatchChangeFinished(newHolder, false)
        }
        return false
    }

    override fun runPendingAnimations() {
        if (pendingMoves.isEmpty() && pendingAdditions.isEmpty()) return

        if (pendingMoves.isNotEmpty()) {
            val moves = pendingMoves.toList()
            pendingMoves.clear()
            for (move in moves) {
                animateMoveImpl(move.holder, move.fromX, move.fromY, move.toX, move.toY)
            }
        }

        if (pendingAdditions.isNotEmpty()) {
            val additions = pendingAdditions.toList()
            pendingAdditions.clear()
            for (holder in additions) {
                animateAddImpl(holder)
            }
        }
    }

    private fun animateAddImpl(holder: RecyclerView.ViewHolder) {
        val view = holder.itemView
        val animator = view.animate()
        addAnimations[holder] = animator
        animator.alpha(1f)
            .translationY(0f)
            .setDuration(addDuration)
            .setInterpolator(interpolator)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    dispatchAddStarting(holder)
                }

                override fun onAnimationCancel(animation: Animator) {
                    view.alpha = 1f
                    view.translationY = 0f
                }

                override fun onAnimationEnd(animation: Animator) {
                    animator.setListener(null)
                    if (addAnimations.remove(holder) != null) {
                        view.alpha = 1f
                        view.translationY = 0f
                        dispatchAddFinished(holder)
                        dispatchFinishedWhenDone()
                    }
                }
            })
            .start()
    }

    private fun animateMoveImpl(
        holder: RecyclerView.ViewHolder,
        fromX: Int,
        fromY: Int,
        toX: Int,
        toY: Int,
    ) {
        val view = holder.itemView
        val deltaX = toX - fromX
        val deltaY = toY - fromY
        val animator = view.animate()
        moveAnimations[holder] = animator
        if (deltaX != 0) {
            animator.translationX(0f)
        }
        if (deltaY != 0) {
            animator.translationY(0f)
        }
        animator.setDuration(moveDuration)
            .setInterpolator(interpolator)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    dispatchMoveStarting(holder)
                }

                override fun onAnimationCancel(animation: Animator) {
                    if (deltaX != 0) view.translationX = 0f
                    if (deltaY != 0) view.translationY = 0f
                }

                override fun onAnimationEnd(animation: Animator) {
                    animator.setListener(null)
                    if (moveAnimations.remove(holder) != null) {
                        view.translationX = 0f
                        view.translationY = 0f
                        dispatchMoveFinished(holder)
                        dispatchFinishedWhenDone()
                    }
                }
            })
            .start()
    }

    override fun endAnimation(item: RecyclerView.ViewHolder) {
        val view = item.itemView
        addAnimations.remove(item)?.let { animator ->
            animator.setListener(null)
            animator.cancel()
            view.alpha = 1f
            view.translationY = 0f
            dispatchAddFinished(item)
        }
        moveAnimations.remove(item)?.let { animator ->
            animator.setListener(null)
            animator.cancel()
            view.translationX = 0f
            view.translationY = 0f
            dispatchMoveFinished(item)
        }
        if (pendingAdditions.remove(item)) {
            view.alpha = 1f
            view.translationY = 0f
            dispatchAddFinished(item)
        }
        val moveIterator = pendingMoves.iterator()
        while (moveIterator.hasNext()) {
            val move = moveIterator.next()
            if (move.holder === item) {
                view.translationX = 0f
                view.translationY = 0f
                moveIterator.remove()
                dispatchMoveFinished(item)
            }
        }
        dispatchFinishedWhenDone()
    }

    override fun endAnimations() {
        for (i in pendingMoves.lastIndex downTo 0) {
            val move = pendingMoves.removeAt(i)
            move.holder.itemView.translationX = 0f
            move.holder.itemView.translationY = 0f
            dispatchMoveFinished(move.holder)
        }
        for (i in pendingAdditions.lastIndex downTo 0) {
            val holder = pendingAdditions.removeAt(i)
            holder.itemView.alpha = 1f
            holder.itemView.translationY = 0f
            dispatchAddFinished(holder)
        }
        val activeAdds = addAnimations.entries.toList()
        addAnimations.clear()
        for ((holder, animator) in activeAdds) {
            animator.setListener(null)
            animator.cancel()
            holder.itemView.alpha = 1f
            holder.itemView.translationY = 0f
            dispatchAddFinished(holder)
        }
        val activeMoves = moveAnimations.entries.toList()
        moveAnimations.clear()
        for ((holder, animator) in activeMoves) {
            animator.setListener(null)
            animator.cancel()
            holder.itemView.translationX = 0f
            holder.itemView.translationY = 0f
            dispatchMoveFinished(holder)
        }
        dispatchAnimationsFinished()
    }

    override fun isRunning(): Boolean {
        return pendingAdditions.isNotEmpty() ||
            pendingMoves.isNotEmpty() ||
            addAnimations.isNotEmpty() ||
            moveAnimations.isNotEmpty()
    }

    private fun dispatchFinishedWhenDone() {
        if (!isRunning) {
            dispatchAnimationsFinished()
        }
    }
}

package com.github.andreyasadchy.xtra.ui.chat
import android.view.Choreographer
import android.os.SystemClock
import androidx.recyclerview.widget.RecyclerView
class ChatItemAnimator(val distance:Float){var addDuration=170L;var moveDuration=170L}
fun main(){
 for(mode in listOf("classic","adaptive","step"))for(hz in listOf(60,90,120)){
    SystemClock.t=5000
    val list=RecyclerView()
    val controller=SmoothChatScrollController(list,mode,{})
    controller.onNewMessage(19)
    if(mode=="step")check(list.gap==0 && list.itemAnimator==null)
    else check(list.itemAnimator?.addDuration==if(mode=="classic")170L else 120L)
    var count=0
    while(Choreographer.frame!=null){
        check(count++<100)
        SystemClock.t=5000L+count*1000/hz
        Choreographer.frame!!.doFrame(5000000000L+count*1000000000L/hz)
    }
    check(list.gap==0)
    list.gap=40
    controller.onNewMessage(19)
    if(mode=="classic")check(list.delay==300L)
    if(mode=="adaptive")check(list.delay in 80L..180L)
    println("$mode $hz Hz, $count frames, pause ${list.delay} ms")
    list.listener!!.onScrollStateChanged(list,1)
    list.gap=80
    controller.onNewMessage(19)
    check(list.gap==80 && list.delay==0L)
    controller.scrollToBottom(19,false)
    check(list.gap==0)
    list.gap=45
    list.listener!!.onScrollStateChanged(list,1)
    controller.setMotion("step")
    controller.setMotion("classic")
    controller.setMotion("adaptive")
    controller.onNewMessage(19)
    check(list.gap==45 && list.itemAnimator?.addDuration==120L)
    controller.scrollToBottom(19,false)
    check(list.gap==0)
    controller.detach()
    check(list.listener==null && Choreographer.frame==null)
 }
}


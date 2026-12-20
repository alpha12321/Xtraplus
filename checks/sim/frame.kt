package android.view
object Choreographer {
 fun getInstance()=this
 interface FrameCallback {fun doFrame(frameTimeNanos:Long)}
 var frame:FrameCallback?=null
 fun postFrameCallback(f:FrameCallback){frame=f}
 fun removeFrameCallback(f:FrameCallback){frame=null}
}

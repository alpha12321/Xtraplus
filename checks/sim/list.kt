package androidx.recyclerview.widget
import com.github.andreyasadchy.xtra.ui.chat.ChatItemAnimator
class LinearLayoutManager { fun findLastVisibleItemPosition()=18 }
class RecyclerView {
 companion object {const val SCROLL_STATE_IDLE=0;const val SCROLL_STATE_DRAGGING=1;const val SCROLL_STATE_SETTLING=2;const val NO_POSITION=-1}
 open class OnScrollListener {open fun onScrolled(recyclerView:RecyclerView,dx:Int,dy:Int){}; open fun onScrollStateChanged(recyclerView:RecyclerView,newState:Int){}}
 var listener:OnScrollListener?=null
 fun addOnScrollListener(l:OnScrollListener){listener=l}
 fun removeOnScrollListener(l:OnScrollListener){listener=null}
 val display=this;val refreshRate=60f
 val resources=this;val displayMetrics=this;val density=3f
 val adapter=this;val itemCount=20;val height=1200;val isAttachedToWindow=true
 var itemAnimator:ChatItemAnimator?=null
 val layoutManager=LinearLayoutManager()
 var gap=200
 fun computeVerticalScrollRange()=height+gap
 fun computeVerticalScrollExtent()=height
 fun computeVerticalScrollOffset()=0
 fun canScrollVertically(d:Int)=gap>0
 fun scrollBy(x:Int,y:Int){gap-=y}
 fun scrollToPosition(p:Int){gap=0}
 var delay=0L
 fun postDelayed(r:Runnable,d:Long){delay=d}
 fun removeCallbacks(r:Runnable){delay=0}
}

package com.github.andreyasadchy.xtra.ui.player
fun main() {
 var checks=0
 for(w in listOf(260,320,360,393,412,474,520,614,664,710,800,1024))
 for(h in listOf(w*9/16,360,412))
 for(count in 2..12)
 for(xAnchor in listOf(88f,w-98f)) for(y in listOf(h-57,h-42)) {
   val boxes=speedTiles(w.toFloat(),h.toFloat(),y.toFloat(),count,xAnchor)
   check(boxes.size==count)
   check(boxes.all { it.bottom < y-20 })
   if(w>=count*54+16) check(boxes.map{it.top}.distinct().size==1)
   for((i,b) in boxes.withIndex()){
     check(b.left>=0 && b.top>=0 && b.right<=w && b.bottom<=h)
     for(x in listOf(b.left+.1f,(b.left+b.right)/2,b.right-.1f))
     for(v in listOf(b.top+.1f,(b.top+b.bottom)/2,b.bottom-.1f)){
      check(boxes.indexOfFirst{it.contains(x,v)}==i)
      checks++
     }
   }
   check(boxes.none { it.contains(0f,0f) })
 }
 println("Passed $checks hit tests")
}

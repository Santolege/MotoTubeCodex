package com.mototube.app.stream

class LikeQueue {
    companion object { val levels=listOf(25,50,75,100,125,150,200) }
    private val pending=linkedSetOf<Int>()
    fun observe(likes:Long,played:(Int)->Boolean) {
        for(level in levels) if(likes>=level && !played(level)) pending.add(level)
    }
    fun next()=pending.firstOrNull()
    fun started(level:Int){pending.remove(level)}
    fun reset(){pending.clear()}
}

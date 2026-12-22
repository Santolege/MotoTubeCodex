import com.mototube.app.stream.LikeQueue

fun main(){
    val q=LikeQueue()
    val played=mutableSetOf<Int>()
    fun count(total:Long)=q.observe(total){it in played}
    count(24)
    check(q.next()==null)
    count(25)
    count(25)
    count(126)
    for(n in listOf(25,50,75,100,125)){
        check(q.next()==n)
        q.started(n)
        played.add(n)
        count(126)
    }
    check(q.next()==null)
    count(0)
    count(200)
    check(q.next()==150)
    q.started(150)
    check(q.next()==200)
    q.reset()
    check(q.next()==null)
    q.observe(75){it==50}
    q.started(25)
    check(q.next()==75)
    println("Like milestone checks passed")
}

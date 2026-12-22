package com.mototube.app.stream

import android.graphics.*
import kotlin.math.*

/** Coordinates are in a 400-unit square. No bitmap or particle allocations per frame. */
class WinterShow(private val c:Canvas) {
    private val ink=0xff14274a.toInt()
    private val ice=0xffb7edff.toInt()
    private val white=Color.WHITE
    private val gold=0xffffd353.toInt()
    private val red=0xffee3054.toInt()
    private val blue=0xff297aec.toInt()
    private val pine=0xff007c6a.toInt()
    private val mint=0xff36dbae.toInt()
    private val skin=0xffffc29a.toInt()
    private val brown=0xffa04c35.toInt()
    private val colors=intArrayOf(gold,red,ice,mint,white)
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap=Paint.Cap.ROUND
        textAlign=Paint.Align.CENTER
        typeface=Typeface.DEFAULT_BOLD
        textSize=18f
    }
    private val path=Path()
    private var t=0f
    private var beat=0f
    private fun dot(x:Float,y:Float,r:Float,col:Int) {
        p.color=col
        c.drawCircle(x,y,r,p)
    }
    private fun bar(x:Float,y:Float,u:Float,v:Float,w:Float,col:Int){
        p.color=col
        p.strokeWidth=w
        c.drawLine(x,y,u,v,p)
    }
    private fun box(x:Float,y:Float,w:Float,h:Float,r:Float,col:Int){
        p.color=col
        c.drawRoundRect(x-w/2,y-h/2,x+w/2,y+h/2,r,r,p)
    }
    private fun star(x:Float,y:Float,r:Float,col:Int,angle:Float=0f) {
        path.rewind()
        for(i in 0..9){
            val a=angle+i*0.6283185f-1.57f
            val z=if(i%2==0) r else r*.45f
            if(i==0) path.moveTo(x+cos(a)*z,y+sin(a)*z)
            else path.lineTo(x+cos(a)*z,y+sin(a)*z)
        }
        path.close()
        p.color=col
        c.drawPath(path,p)
    }
    private fun eyes(y:Float,spacing:Float=12f) {
        for(i in -1..1 step 2){
            val x=i*spacing
            dot(x,y,4f,ink)
            dot(x-1f,y-1.4f,1.5f,white)
            dot(x*1.55f,y+9f,4f,0x99ff6577.toInt())
        }
        p.color=ink
        p.style=Paint.Style.STROKE
        p.strokeWidth=2.5f
        c.drawArc(-7f,y+3,7f,y+15,15f,150f,false,p)
        p.style=Paint.Style.FILL
    }
    private fun present(x:Float,y:Float,z:Float,col:Int){
        c.save()
        c.translate(x,y)
        c.rotate(12f*beat)
        c.scale(z,z)
        box(0f,0f,34f,30f,4f,col)
        box(0f,-12f,39f,8f,3f,col)
        bar(0f,-15f,0f,13f,6f,gold)
        for(i in -1..1 step 2){
            dot(i*6f,-20f,7f,gold)
            dot(i*7f,-21f,3f,col)
        }
        c.restore()
    }
    private fun snow(){
        dot(0f,-47f,52f,ice)
        dot(-3f,-51f,47f,white)
        for(i in -1..1 step 2){
            val y=-86f+beat*15*i
            bar(i*33f,-64f,i*76f,y,7f,brown)
            dot(i*76f,y,11f,red)
        }
        for(i in 0..2) dot(0f,-62f+i*19,4f,ink)
        bar(21f,-94f,34f,-57f,14f,red)
        box(0f,-90f,78f,17f,8f,red)
        dot(0f,-124f,38f,white)
        eyes(-127f)
        bar(0f,-120f,12f,-119f,6f,0xffff821a.toInt())
        box(0f,-167f,48f,39f,7f,ink)
        box(0f,-156f,48f,8f,2f,red)
        box(0f,-150f,78f,9f,4f,ink)
        for(i in 0..2){
            val a=t*3.4f+i*2.0944f
            val x=76f*cos(a)
            val y=-101f-150f*abs(sin(a))
            dot(x,y,13f,ice)
            dot(x-2,y-3,10f,white)
            star(x,y,7f,colors[i],a)
        }
    }
    private fun tree() {
        box(0f,-19f,34f,44f,4f,brown)
        for(j in 0..2){
            val y=-28f-j*47
            val w=77f-j*14
            path.rewind()
            path.moveTo(0f,y-97)
            path.lineTo(w,y)
            path.quadTo(0f,y+29,-w,y)
            path.close()
            p.color=if(j==1) 0xff009e7b.toInt() else pine
            c.drawPath(path,p)
            for(i in -4..4) {
                val x=w*i*.215f
                val h=y-abs(i)*3
                dot(x,h,w*.134f,ice)
                dot(x,h-3,w*.127f,white)
                if(i%2==0) dot(x*.84f,h-16,5f,colors[(i+5+j+(t*4).toInt())%5])
            }
        }
        star(0f,-217f,25f+beat*3,gold,t)
        star(0f,-217f,13f,white,t)
        dot(0f,-89f,22f,mint)
        eyes(-95f,9f)
    }
    private fun frost(girl:Boolean) {
        val coat=if(girl) blue else red
        val trim=if(girl) ice else white
        for(i in -1..1 step 2){
            box(i*21f,-8f,37f,17f,7f,ink)
            val y=if(girl) -116f+i*beat*27 else if(i==1) -95f else -132f+beat*26
            bar(i*33f,-104f,i*69f,y,25f,coat)
            dot(i*64f,y,13f,trim)
            dot(i*74f,y,11f,coat)
        }
        path.rewind()
        path.moveTo(-29f,-128f)
        path.lineTo(29f,-128f)
        path.lineTo(55f,-26f)
        path.quadTo(0f,-12f,-55f,-26f)
        path.close()
        p.color=coat
        c.drawPath(path,p)
        box(0f,-22f,115f,17f,8f,trim)
        bar(0f,-123f,0f,-29f,10f,trim)
        box(0f,-69f,88f,10f,4f,ink)
        box(0f,-69f,20f,15f,4f,gold)
        dot(0f,-147f,45f,if(girl) gold else white)
        dot(0f,-150f,35f,skin)
        eyes(-154f)
        if(girl){
            for(i in -1..1 step 2){
                for(j in 0..6) dot(i*(34f+j*2)+beat*j,-135f+j*8,8f-j*.53f,gold)
                star(i*46f+beat*6,-82f,11f,white,t)
            }
            for(i in -3..3) {
                val y=-182f-29f*cos(i*.49f)
                bar(i*10f,-176f,i*13f,y,14f,blue)
                dot(i*13f,y,5f,white)
            }
            star(0f,-193f,13f,gold)
        } else {
            for(i in -3..3) dot(i*10f,-110f-abs(i)*7,16f,white)
            for(i in -1..1 step 2) dot(i*11f,-139f,11f,white)
            dot(0f,-145f,8f,red)
            box(0f,-190f,74f,44f,22f,red)
            dot(28f,-204f,12f,white)
            bar(74f,-10f,74f,-180f,6f,gold)
            star(74f,-186f,21f,ice,t)
            star(74f,-186f,12f,white,-t)
        }
        box(0f,-176f,86f,14f,7f,trim)
    }
    private fun deer(){
        for(i in -1..1 step 2){
            val x=i*32f
            bar(x,-45f,x+beat*24,-5f,12f,brown)
            box(x+beat*24,-5f,21f,12f,5f,ink)
        }
        dot(-55f,-67f,13f,white)
        box(0f,-62f,112f,62f,30f,brown)
        bar(32f,-66f,49f,-121f,36f,brown)
        bar(27f,-99f,63f,-87f,12f,red)
        dot(58f,-84f,7f,gold)
        c.save()
        c.translate(52f,-130f)
        for(i in -1..1 step 2){
            bar(i*17f,-25f,i*36f,-71f,7f,gold)
            bar(i*26f,-44f,i*48f,-51f,6f,gold)
            bar(i*30f,-58f,i*27f,-75f,6f,gold)
            bar(i*27f,-16f,i*50f,-30f,16f,brown)
        }
        dot(0f,0f,39f,brown)
        dot(0f,16f,23f,skin)
        eyes(-6f)
        dot(0f,7f,12f+beat*2,red)
        dot(-3f,4f,3f,white)
        c.restore()
    }
    private fun fireworks(x:Float,y:Float,a:Float,col:Int){
        val f=a%1f
        for(i in 0..15){
            val angle=i*.3926991f
            val r=80f*f
            val dx=cos(angle)*r
            val dy=sin(angle)*r
            bar(x+dx*.78f,y+dy*.78f+20*f*f,x+dx,y+dy+20*f*f,4f-f*3,col)
            dot(x+dx,y+dy+20*f*f,3f*(1-f),white)
        }
    }
    fun draw(level:Int,elapsed:Long,w:Int,h:Int) {
        t=elapsed*.001f
        beat=sin(t*6f)
        val unit=min(w,h)/400f
        val intro=(t/1.4f).coerceIn(0f,1f)
        val exit=((t-8.4f)/1.7f).coerceIn(0f,1f)
        val q=1-intro
        val dx=(exit*exit-q*q)*(w/unit*.5f+230f)
        c.save()
        c.translate(w*.5f,h*.5f)
        c.scale(unit,unit)
        c.translate(dx,0f)
        val badge=if(level==200) gold else white
        box(0f,-171f,192f,38f,19f,badge)
        box(0f,-171f,188f,34f,17f,ink)
        p.color=badge
        c.drawText(title,0f,-165f,p)
        for(i in -1..1 step 2) star(i*76f,-171f,10f,gold,t*i)
        c.translate(0f,145f)
        p.color=0x55112851
        c.drawOval(-85f,-4f,85f,14f,p)
        when(level){
            25 -> { c.rotate(5*beat); snow() }
            75 -> {
                c.translate(0f,-24f*abs(beat))
                c.rotate(13*beat)
                tree()
                for(i in -1..1 step 2) present(i*94f,-28f+beat*i*20,1f,red)
            }
            100 -> {
                c.rotate(4*beat)
                frost(false)
                for(i in 0..4){
                    val f=(t*.48f+i*.2f)%1f
                    present(-72f+196*f,-112f-161*sin(f*3.14159f)+89*f,.85f,if(i%2==0) pine else blue)
                }
            }
            125 -> {
                c.translate(sin(t*2)*49,cos(t*4)*10-15)
                c.rotate(12*beat)
                for(i in 0..11){
                    val a=t*2+i*.5236f
                    star(110f*cos(a),-121f+110*sin(a),7f+3*cos(a),ice,-a)
                }
                c.scale(.25f+.75f*abs(cos(t*2)),1f)
                frost(true)
            }
            150 -> {
                c.translate(24f,-40f-28f*abs(beat))
                c.scale(.81f,.81f)
                bar(-193f,-55f,-34f,-57f,4f,gold)
                bar(-210f,-10f,-78f,-10f,7f,gold)
                bar(-78f,-10f,-64f,-24f,7f,gold)
                for(i in 0..2) present(-185f+39*i,-72f-12*sin(i+t*4),1f,if(i==1) blue else pine)
                box(-146f,-43f,125f,44f,16f,red)
                star(-146f,-43f,15f,gold,t)
                deer()
            }
            200 -> {
                fireworks(-90f,-209f,t*.8f,gold)
                fireworks(90f,-200f,t*.8f+.5f,ice)
                for(i in -2..2){
                    c.save()
                    c.translate(i*73f,-abs(sin(t*5+i))*19)
                    val scale=if(i==0) .87f else .5f
                    c.scale(scale,scale)
                    c.rotate(7*sin(t*5+i))
                    when(i){-2,2 -> tree(); -1 -> snow(); 0 -> frost(false); else -> frost(true)}
                    c.restore()
                }
            }
        }
        c.restore()
    }
    var title=""
}

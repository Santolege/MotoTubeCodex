package com.mototube.app.ui
internal object MotoCore {
    init { System.loadLibrary("moto") }
    external fun budget(thermal:Int,cost:Int):Int
    external fun reactions(delta:Long):Int
    external fun milestone(likes:Long,played:Int):Int
    external fun voice(uk:Int,ru:Int,marker:Int,balance:Int):Int
}

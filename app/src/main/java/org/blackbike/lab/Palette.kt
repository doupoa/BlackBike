package org.blackbike.lab

import android.graphics.Color

// These are drawing colors, not a system brightness or refresh-rate override.
class Palette(val night:Boolean){
    val main=if(night)Color.rgb(218,49,36) else Color.WHITE
    val accent=if(night)Color.rgb(236,60,41) else Color.rgb(156,255,120)
    val secondary=if(night)Color.rgb(190,44,32) else Color.rgb(164,178,182)
    val warning=if(night)Color.rgb(255,92,65) else Color.rgb(255,183,75)
    val divider=if(night)Color.rgb(111,26,20) else Color.rgb(58,69,65)
    val arc=if(night)Color.rgb(76,15,11) else Color.rgb(40,52,46)
    val tick=if(night)Color.rgb(146,31,23) else Color.rgb(83,100,97)
    val surface=if(night)Color.rgb(16,3,2) else Color.rgb(18,23,23)
    val button=if(night)Color.rgb(35,6,4) else Color.rgb(28,34,36)
}

package org.blackbike.lab
import android.content.Context
import android.hardware.*
import kotlin.math.*

class Compass(ctx:Context):SensorEventListener{
    private val manager=ctx.getSystemService(SensorManager::class.java)!!
    private val sensor=manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val m=FloatArray(9)
    private var last=0L
    private var heading:Double?=null
    var low=false
    val magnetic get()=heading?.takeIf{clock()-last<3000}
    fun start(){sensor?.let{manager.registerListener(this,it,200000)}}
    fun stop(){manager.unregisterListener(this);heading=null}
    override fun onAccuracyChanged(s:Sensor?,accuracy:Int){}
    override fun onSensorChanged(e:SensorEvent){
        SensorManager.getRotationMatrixFromVector(m,e.values)
        // Project the phone's top edge direction into the horizontal plane.
        low=e.accuracy<2 || (e.values.size>=5 && e.values[4]>0.7) || hypot(m[1],m[4])<0.25
        if(low){heading=null;return}
        val x=Math.toDegrees(atan2(m[1].toDouble(),m[4].toDouble()))
        val prev=heading
        heading=((if(prev==null)x else prev+0.38*angleDelta(x,prev))+360)%360
        last=clock()
    }
}
fun compassName(d:Double)=listOf("北","东北","东","东南","南","西南","西","西北")[((d+22.5)/45).toInt()%8]+" "+(d.roundToInt()%360)+"°"

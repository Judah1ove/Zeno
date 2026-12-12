package app.opentv.ui.artwork

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.drawable.Drawable
import android.media.FaceDetector
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.*

internal data class PosterCrop(val usable:Boolean,val portrait:Boolean,val horizontalBias:Float=0f)

/** Crop without distortion; faces take precedence over a bounded edge-energy fallback. */
internal object PosterCropping {
    fun frame(width:Int,height:Int,subjectX:Float?=null):PosterCrop {
        if(width<=0 || height<=0) return PosterCrop(false,false)
        val ratio=width.toFloat()/height
        val cropWidth=minOf(width.toFloat(),height*2f/3f)
        val cropHeight=minOf(height.toFloat(),width*1.5f)
        if(cropWidth<120 || cropHeight<180) return PosterCrop(false,ratio in .5f.. .85f)
        val left=((subjectX ?: width/2f)-cropWidth/2f).coerceIn(0f,width-cropWidth)
        val bias=if(width==cropWidth.toInt()) 0f else (left/(width-cropWidth)*2-1).coerceIn(-1f,1f)
        return PosterCrop(true,ratio in .5f.. .85f,bias)
    }
    fun inspect(drawable:Drawable):PosterCrop {
        val width=drawable.intrinsicWidth;val height=drawable.intrinsicHeight
        val initial=frame(width,height)
        if(!initial.usable || initial.portrait) return initial
        // At most 320×320 pixels, no service/model/download, no work on the main thread.
        val factor=minOf(1f,320f/max(width,height));val w=max(2,(width*factor).toInt()/2*2);val h=max(2,(height*factor).toInt())
        val sample=drawable.toBitmap(w,h,Bitmap.Config.RGB_565).copy(Bitmap.Config.RGB_565,false)
        return try {
            val faces=arrayOfNulls<FaceDetector.Face>(8)
            val count=runCatching {FaceDetector(w,h,faces.size).findFaces(sample,faces)}.getOrDefault(0)
            var subject:Float?=null
            if(count>0) {
                val face=faces.take(count).filterNotNull().maxByOrNull {it.eyesDistance()}
                face?.let {val point=PointF();it.getMidPoint(point);subject=point.x/w*width}
            }
            if(subject==null) {
                val energy=FloatArray(w)
                for(x in 1 until w-1) for(y in 1 until h-1 step 2) {
                    fun light(color:Int)=((color shr 16 and 255)*.299f+(color shr 8 and 255)*.587f+(color and 255)*.114f)
                    energy[x]+=abs(light(sample.getPixel(x-1,y))-light(sample.getPixel(x+1,y)))
                }
                val span=(h*2f/3f).toInt().coerceIn(1,w)
                val total=energy.sum().coerceAtLeast(1f)
                var best=-Float.MAX_VALUE;var center=w/2f
                for(left in 0..w-span step 2) {
                    val candidate=left+span/2f
                    val score=(left until left+span).sumOf {energy[it].toDouble()}.toFloat()/total-.12f*abs(candidate-w/2f)/w
                    if(score>best){best=score;center=candidate}
                }
                subject=center/w*width
            }
            frame(width,height,subject)
        } finally {sample.recycle()}
    }
}

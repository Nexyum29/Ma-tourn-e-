package fr.matournee.alpha

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

/** The same Hent Mat ermine badge, now in a native MapLibre symbol. */
internal object NativePinGlyph{
    fun bitmap(color:Int,priority:String,selected:Boolean):Bitmap{
        val bitmap=Bitmap.createBitmap(64,68,Bitmap.Config.ARGB_8888)
        bitmap.density=320
        val canvas=Canvas(bitmap);canvas.scale(2f,2f)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        val rect=RectF(2f,1.5f,30f,25f)
        paint.color=color;paint.strokeWidth=1.6f
        canvas.drawLine(16f,25f,16f,31f,paint)
        paint.color=Color.WHITE;canvas.drawCircle(16f,31f,3f,paint)
        paint.color=color;canvas.drawCircle(16f,31f,2f,paint)
        val badge=Path()
        when(priority){
            "first"->{badge.moveTo(16f,1.5f);badge.lineTo(30f,8f);badge.lineTo(30f,25f);badge.lineTo(2f,25f);badge.lineTo(2f,8f);badge.close()}
            "last"->{badge.moveTo(2f,1.5f);badge.lineTo(30f,1.5f);badge.lineTo(30f,18f);badge.lineTo(16f,25f);badge.lineTo(2f,18f);badge.close()}
            else->badge.addRoundRect(rect,5f,5f,Path.Direction.CW)
        }
        paint.color=Color.WHITE;paint.style=Paint.Style.FILL;canvas.drawPath(badge,paint)
        paint.color=color;paint.style=Paint.Style.STROKE;paint.strokeWidth=if(selected)2.3f else 1.65f;canvas.drawPath(badge,paint)
        paint.style=Paint.Style.FILL
        val ermine=Path().apply{
            moveTo(12f,7.6f);cubicTo(11f,12.5f,8.5f,16.8f,4f,19.3f)
            lineTo(9.5f,18.4f);lineTo(12f,23f);lineTo(14.5f,18.4f);lineTo(20f,19.3f)
            cubicTo(15.5f,16.8f,13f,12.5f,12f,7.6f);close()
            addCircle(12f,2.5f,1.8f,Path.Direction.CW);addCircle(7.1f,6.1f,1.8f,Path.Direction.CW);addCircle(16.9f,6.1f,1.8f,Path.Direction.CW)
        }
        canvas.save();canvas.translate(7f,if(priority=="first")6f else if(priority=="last")2f else 4f)
        canvas.scale(.75f,.75f);canvas.drawPath(ermine,paint);canvas.restore()
        return bitmap
    }
}

internal object NativePinStyle{
    const val SOURCE="hent-native-stop-source"
    const val ICONS="hent-native-stop-icons"
    const val NAMES="hent-native-stop-names"
    fun install(s:Style){
        s.addSource(GeoJsonSource(SOURCE,"""{"type":"FeatureCollection","features":[]}"""))
        s.addLayer(SymbolLayer(ICONS,SOURCE).withProperties(
            iconImage(Expression.get("icon")),iconAnchor("bottom"),iconAllowOverlap(true),iconIgnorePlacement(true),
            iconPitchAlignment("viewport"),iconRotationAlignment("viewport"),iconOffset(Expression.get("offset")),
            iconSize(Expression.interpolate(Expression.linear(),Expression.zoom(),Expression.stop(10,.58),Expression.stop(14,.72),Expression.stop(17,1.0),Expression.stop(19,1.08)))))
        s.addLayer(SymbolLayer(NAMES,SOURCE).withProperties(
            textField(Expression.get("name")),textSize(11f),textColor("#17392D"),textHaloColor("#FFFFFF"),textHaloWidth(1.7f),
            textOffset(arrayOf(0f,-3.3f)),textAllowOverlap(false),textOptional(true)))
    }
}

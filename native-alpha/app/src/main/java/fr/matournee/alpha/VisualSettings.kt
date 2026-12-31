package fr.matournee.alpha
import android.content.SharedPreferences
import org.json.JSONObject

internal data class VisualSettings(val theme:String,val display:DeliveryPrefs){
    fun encode()=JSONObject().put("theme",theme).put("processed",display.showProcessed).put("labels",display.labels)
        .put("color",display.defaultColor).put("flat",display.flat).put("speedLimit",display.speedLimit).put("arrival",display.arrivalMode)
    fun write(e:SharedPreferences.Editor):SharedPreferences.Editor=e.putString("appearanceTheme",theme)
        .putBoolean("showProcessed",display.showProcessed).putString("mapLabels",display.labels).putString("defaultColor",display.defaultColor)
        .putBoolean("mapFlat",display.flat).putBoolean("speedLimit",display.speedLimit).putBoolean("arrivalMode",display.arrivalMode)
        .putString("visualSettings",encode().toString())
    companion object{
        fun decode(j:JSONObject):VisualSettings{
            val theme=j.getString("theme");val labels=j.getString("labels");val color=j.getString("color")
            checkData(theme in HentPalette.keys&&labels in listOf("auto","names","numbers-only")&&color in STOP_COLORS)
            return VisualSettings(theme,DeliveryPrefs(j.getBoolean("processed"),labels,color,j.getBoolean("flat"),j.optBoolean("speedLimit"),j.optBoolean("arrival",true)))
        }
    }
}

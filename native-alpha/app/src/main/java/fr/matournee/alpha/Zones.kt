package fr.matournee.alpha

import kotlin.math.*
internal object ZoneMath {
    fun valid(poly:List<GeoPoint>):Boolean {
        if(poly.size<3||poly.size>160||poly.any{!it.valid})return false
        val origin=poly.first()
        var area=0.0
        for(i in poly.indices){
            val a=poly[i];val b=poly[(i+1)%poly.size]
            area+=(a.longitude-origin.longitude)*(b.latitude-origin.latitude)-(b.longitude-origin.longitude)*(a.latitude-origin.latitude)
        }
        return abs(area)>1e-12
    }
    fun contains(poly:List<GeoPoint>,point:GeoPoint):Boolean{
        if(!valid(poly)||!point.valid)return false
        var inside=false;var j=poly.lastIndex
        for(i in poly.indices){
            val a=poly[j];val b=poly[i];val dx=b.longitude-a.longitude;val dy=b.latitude-a.latitude
            val ux=point.longitude-a.longitude;val uy=point.latitude-a.latitude;val len=dx*dx+dy*dy
            if(len>0&&abs(dx*uy-dy*ux)<=1e-10*sqrt(len)&&ux*dx+uy*dy>=0&&ux*dx+uy*dy<=len)return true
            if((a.latitude>point.latitude)!=(b.latitude>point.latitude)&&point.longitude<(b.longitude-a.longitude)*(point.latitude-a.latitude)/(b.latitude-a.latitude)+a.longitude)inside=!inside
            j=i
        }
        return inside
    }
    fun group(zones:List<List<GeoPoint>>,point:GeoPoint):Int=zones.indexOfFirst{contains(it,point)}.let{if(it<0)zones.size else it}
}


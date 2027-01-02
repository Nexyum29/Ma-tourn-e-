package fr.matournee.alpha

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

internal object DeliveryAction {
    const val ACTION = "fr.matournee.alpha.DELIVERY"
    const val KEY_TARGET = "target"
    const val KEY_SESSION = "session"
    const val KEY_STATUS = "status"
    fun valid(g:Guidance?,target:Long,token:String?,status:String?):Boolean =
        g!=null && !g.isReturn && target==g.targetId && token==g.session && status in listOf("delivered","absent")
}
class NativeGuidanceService:Service(){
    companion object{
        private const val CHANNEL="hent_native_navigation"
        private const val ID=301
        @Volatile var running=false
            private set
        @Volatile var owner:Any?=null
        @Volatile var onStopped:(()->Unit)?=null
        @Volatile var onStarted:(()->Unit)?=null
        internal fun intent(context:Context,g:Guidance)=Intent(context,NativeGuidanceService::class.java)
            .putExtra(DeliveryAction.KEY_TARGET,g.targetId).putExtra(DeliveryAction.KEY_SESSION,g.session)
        fun detach(token:Any){
            if(owner===token){owner=null;onStopped=null;onStarted=null;running=false}
        }
        fun notificationsEnabled(context:Context):Boolean{
            val nm=context.getSystemService(NotificationManager::class.java)
            return nm.areNotificationsEnabled()&&nm.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
        }
        fun channel(context:Context){
            val nm=context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL,"Navigation Hent Mat",NotificationManager.IMPORTANCE_DEFAULT).apply{
                description="Guidage actif et accès aux actions de livraison"
                setSound(null,null);enableVibration(false);lockscreenVisibility=Notification.VISIBILITY_PRIVATE
            })
        }
    }
    private var serviceOwner:Any?=null
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val token=intent?.getStringExtra(DeliveryAction.KEY_SESSION)
        val target=intent?.getLongExtra(DeliveryAction.KEY_TARGET,0)?:0
        val returning=target==RETURN_TARGET_ID
        val currentOwner=owner
        if(token.isNullOrBlank()||(target<1&&!returning)||currentOwner==null){stopSelf();return START_NOT_STICKY}
        serviceOwner=currentOwner
        try{
            channel(this)
            fun pending(kind:String,request:Int):PendingIntent {
                val launch=Intent(this,MainActivity::class.java).setAction(DeliveryAction.ACTION)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(DeliveryAction.KEY_TARGET,target).putExtra(DeliveryAction.KEY_SESSION,token).putExtra(DeliveryAction.KEY_STATUS,kind)
                // Token in Intent data ensures a delayed PendingIntent cannot act on a newer stop.
                launch.data=android.net.Uri.parse("hent-alpha://delivery/$token/$target/$kind")
                return PendingIntent.getActivity(this,request,launch,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
            val open=pending("open",401)
            val builder=Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_hent_delivery)
                .setContentTitle("Hent Mat · GPS actif").setContentText(if(returning)"Retour au point d’arrivée"else"Tournée en cours")
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_NAVIGATION)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(false).setLocalOnly(true)
            if(!returning)builder
                .addAction(Notification.Action.Builder(android.R.drawable.checkbox_on_background,"Livré",pending("delivered",402)).build())
                .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Absent",pending("absent",403)).build())
            builder.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_mylocation,"Réouvrir",open).build())
            if(Build.VERSION.SDK_INT>=31)builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            val notice=builder.build()
            if(Build.VERSION.SDK_INT>=29)startForeground(ID,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)else startForeground(ID,notice)
            running=true;onStarted?.invoke()
        }catch(_:Exception){stopSelf()}
        return START_NOT_STICKY
    }
    override fun onTaskRemoved(rootIntent:Intent?){stopSelf()}
    override fun onDestroy(){
        if(owner===serviceOwner){running=false;onStopped?.invoke();owner=null;onStopped=null;onStarted=null}
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}


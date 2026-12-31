package fr.matournee.alpha

import androidx.compose.material3.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The original V29.3 palette keys are retained for device-local appearance. */
internal enum class HentPalette(
    val key:String,val title:String,val dark:Boolean,
    val background:Long,val panel:Long,val soft:Long,val ink:Long,val muted:Long,val line:Long,
    val accent:Long,val accentInk:Long,val command:Long,val commandInk:Long,
    val land:String,val water:String,val park:String,val wood:String,val grass:String,
    val road:String,val roadEdge:String,val minor:String,val minorEdge:String,val building:String,val mapText:String
){
    HENT("hent","Hent Mat",false,0xFFF9FCFA,0xFFFFFFFF,0xFFE9F1EB,0xFF19392D,0xFF536D60,0xFFDCE7DF,0xFF238456,0xFFFFFFFF,0xFF153B2E,0xFFF7FCFA,
        "#F4F3EF","#AFD5E5","#DCE9D8","#D8E2D4","#EEEFE9","#AAB5BF","#8495A0","#FDFDFB","#BBC5CA","#C5C9CA","#354857"),
    GLACIER("glacier","Glacier",false,0xFFF5F8FC,0xFFFFFFFF,0xFFE5EDF7,0xFF193550,0xFF526C86,0xFFD8E2EF,0xFF245EDB,0xFFFFFFFF,0xFF173759,0xFFF5FAFF,
        "#EDF2F8","#B8DBEE","#D0E7DC","#BDDECF","#DCECE3","#B1BFCE","#8398AD","#FFFFFF","#C5D0DE","#D6E0EC","#324E68"),
    SAND("sand","Sable",false,0xFFFDFAF3,0xFFFFFAF0,0xFFF0E9DD,0xFF493B2C,0xFF796954,0xFFE4D9C8,0xFF8C5C37,0xFFFFFFFF,0xFF483B2E,0xFFFFF9ED,
        "#F4ECDF","#B8D6DD","#D9E3BE","#CAD8B6","#E4E9CF","#C6B5A1","#978771","#FFFAF0","#D3C3AF","#E3D8C6","#544737"),
    MIDNIGHT("midnight","Midnight",true,0xFF17212F,0xFF1D2938,0xFF2A3848,0xFFEEF4FF,0xFFAFC0D0,0xFF354454,0xFF79D4A6,0xFF103C2D,0xFF121C29,0xFFF4F8FF,
        "#202B38","#253E53","#293D37","#283831","#2E3C38","#687A8D","#364655","#4D5C6B","#303E4C","#394858","#E1EBF7"),
    CONTRAST("contrast","Contraste Pro",true,0xFF101517,0xFF161C20,0xFF30383F,0xFFFFFFFF,0xFFC4CBD0,0xFF4A535B,0xFFFFCF24,0xFF121619,0xFF090D10,0xFFFFDF36,
        "#23292E","#284B62","#2F453A","#30463D","#35433C","#9DAAB3","#29333B","#64727D","#343E46","#454F56","#F1F3F5");
    fun scheme():ColorScheme {
        val base=if(dark)darkColorScheme()else lightColorScheme()
        return base.copy(primary=Color(accent),onPrimary=Color(accentInk),
            primaryContainer=Color(soft),onPrimaryContainer=Color(ink),
            secondary=Color(accent),onSecondary=Color(accentInk),secondaryContainer=Color(soft),onSecondaryContainer=Color(ink),
            tertiary=Color(accent),onTertiary=Color(accentInk),tertiaryContainer=Color(soft),onTertiaryContainer=Color(ink),
            background=Color(background),onBackground=Color(ink),surface=Color(panel),onSurface=Color(ink),
            surfaceVariant=Color(soft),onSurfaceVariant=Color(muted),outline=Color(line),outlineVariant=Color(line),
            inverseSurface=Color(command),inverseOnSurface=Color(commandInk),inversePrimary=Color(accent),
            surfaceTint=Color.Transparent,
            surfaceContainerLowest=Color(panel),surfaceContainerLow=Color(panel),surfaceContainer=Color(background),
            surfaceContainerHigh=Color(soft),surfaceContainerHighest=Color(soft),
            surfaceBright=Color(panel),surfaceDim=Color(background))
    }
    companion object {
        val keys get()=listOf("auto")+entries.map{it.key}
        fun normalize(key:String?)=when(key){"dark"->"midnight";"light"->"hent";else->key?.takeIf{it in keys}?:"auto"}
        fun resolve(key:String?,systemDark:Boolean):HentPalette=entries.firstOrNull{it.key==normalize(key)}?:if(systemDark)MIDNIGHT else HENT
    }
}
@Composable
internal fun HentTheme(palette:HentPalette,content:@Composable ()->Unit){
    val target=palette.scheme()
    @Composable fun c(value:Color):Color { val animated by animateColorAsState(value,tween(240),label="palette");return animated }
    val scheme=target.copy(primary=c(target.primary),onPrimary=c(target.onPrimary),primaryContainer=c(target.primaryContainer),onPrimaryContainer=c(target.onPrimaryContainer),
        background=c(target.background),onBackground=c(target.onBackground),surface=c(target.surface),onSurface=c(target.onSurface),
        surfaceVariant=c(target.surfaceVariant),onSurfaceVariant=c(target.onSurfaceVariant),outline=c(target.outline),outlineVariant=c(target.outlineVariant),
        secondary=c(target.secondary),secondaryContainer=c(target.secondaryContainer),onSecondaryContainer=c(target.onSecondaryContainer),
        inverseSurface=c(target.inverseSurface),inverseOnSurface=c(target.inverseOnSurface),inversePrimary=c(target.inversePrimary),
        surfaceContainer=c(target.surfaceContainer),surfaceContainerHigh=c(target.surfaceContainerHigh),surfaceContainerHighest=c(target.surfaceContainerHighest))
    MaterialTheme(colorScheme=scheme,shapes=Shapes(),content=content)
}

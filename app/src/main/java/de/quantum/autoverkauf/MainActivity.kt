package de.quantum.autoverkauf

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.quantum.autoverkauf.price.Portal
import de.quantum.autoverkauf.ui.AdTextScreen
import de.quantum.autoverkauf.ui.AppTheme
import de.quantum.autoverkauf.ui.BatchImportScreen
import de.quantum.autoverkauf.ui.ListingPreviewScreen
import de.quantum.autoverkauf.ui.ListingViewScreen
import de.quantum.autoverkauf.ui.openInCustomTab
import de.quantum.autoverkauf.ui.CameraScreen
import de.quantum.autoverkauf.ui.HomeScreen
import de.quantum.autoverkauf.ui.PortalScreen
import de.quantum.autoverkauf.ui.PriceScreen
import de.quantum.autoverkauf.ui.ShotListScreen
import de.quantum.autoverkauf.ui.VehicleScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT < 29 && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED
        ) ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        setContent { AppTheme { AppNav() } }
    }
}

@Composable
fun AppNav() {
    val vm: AppViewModel = viewModel()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(nav, startDestination = "home") {
        composable("home") { HomeScreen(vm) { nav.navigate(it) } }
        composable("vehicle") { VehicleScreen(vm, back) }
        composable("shots") {
            ShotListScreen(vm, back,
                onShot = { id -> nav.navigate("camera/$id") },
                onEdit = { id -> nav.navigate("camera/$id?edit=true") },
                onPick = { id -> nav.navigate("camera/$id?pick=true") },
                onImport = { nav.navigate("import") })
        }
        composable(
            "camera/{id}?edit={edit}&pick={pick}",
            arguments = listOf(
                navArgument("edit") { type = NavType.BoolType; defaultValue = false },
                navArgument("pick") { type = NavType.BoolType; defaultValue = false }
            )
        ) { e ->
            CameraScreen(
                vm, e.arguments?.getString("id") ?: "front34l",
                editMode = e.arguments?.getBoolean("edit") ?: false,
                pickMode = e.arguments?.getBoolean("pick") ?: false,
                onBack = back
            )
        }
        composable("price") {
            PriceScreen(vm, back,
                openPortal = { p -> nav.navigate("portal/${p.name}") },
                openListing = { l -> openInCustomTab(ctx, l.url) })
        }
        composable(
            "listing?u={u}&t={t}",
            arguments = listOf(
                navArgument("u") { type = NavType.StringType; defaultValue = "" },
                navArgument("t") { type = NavType.StringType; defaultValue = "" }
            )
        ) { e ->
            ListingViewScreen(e.arguments?.getString("u") ?: "", e.arguments?.getString("t") ?: "", back)
        }
        composable("portal/{p}") { e ->
            val p = runCatching { Portal.valueOf(e.arguments?.getString("p") ?: "") }.getOrDefault(Portal.AS24)
            PortalScreen(vm, p, back)
        }
        composable("ad") { AdTextScreen(vm, back) }
        composable("import") { BatchImportScreen(vm, back) }
        composable("preview") { ListingPreviewScreen(vm, back) }
    }
}

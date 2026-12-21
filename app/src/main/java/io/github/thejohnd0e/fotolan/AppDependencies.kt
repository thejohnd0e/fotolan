package io.github.thejohnd0e.fotolan

import android.app.Application
import android.content.Context
import io.github.thejohnd0e.fotolan.browse.FolderListings
import io.github.thejohnd0e.fotolan.browse.FolderPreviews
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoTrash
import io.github.thejohnd0e.fotolan.settings.ConnectionStore
import io.github.thejohnd0e.fotolan.settings.FrameSettingsStore
import io.github.thejohnd0e.fotolan.smb.SmbPhotoLibrary
import io.github.thejohnd0e.fotolan.smb.SmbjTransport
import io.github.thejohnd0e.fotolan.smb.FolderLister
import io.github.thejohnd0e.fotolan.smb.ShareLister
import io.github.thejohnd0e.fotolan.discovery.LanServerFinder
import io.github.thejohnd0e.fotolan.discovery.ServerFinder
import io.github.thejohnd0e.fotolan.discovery.LocalLan
import io.github.thejohnd0e.fotolan.discovery.NetbiosName
import io.github.thejohnd0e.fotolan.discovery.localLan
import io.github.thejohnd0e.fotolan.thumbs.AndroidThumbnailLoader
import io.github.thejohnd0e.fotolan.thumbs.ThumbnailLoader
import io.github.thejohnd0e.fotolan.viewer.AndroidPhotoLoader
import io.github.thejohnd0e.fotolan.viewer.PhotoLoader
import io.github.thejohnd0e.fotolan.update.HttpUpdateNetwork
import io.github.thejohnd0e.fotolan.update.PackageApkCheck
import io.github.thejohnd0e.fotolan.update.SharedUpdatePrefs
import io.github.thejohnd0e.fotolan.update.Updater
import io.github.thejohnd0e.fotolan.update.updateDir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** What both interfaces need. Tests pass fakes. */
interface AppDependencies {
    val connectionStore: ConnectionStore
    val library: PhotoLibrary
    val trash: PhotoTrash
    val loader: PhotoLoader
    val frameSettings: FrameSettingsStore
    val listings: FolderListings
    val previews: FolderPreviews
    val thumbnails: ThumbnailLoader
    val serverFinder: ServerFinder
    val shareLister: ShareLister
    val folderLister: FolderLister
    val updater: Updater
}

/** Process-wide singletons: one SMB client, one store, one loader of each kind. */
class AppContainer(context: Context) : AppDependencies {
    override val connectionStore: ConnectionStore = ConnectionStore.create(context)
    private val transport = SmbjTransport()
    private val smb = SmbPhotoLibrary(connectionStore::credentials, transport)
    override val library: PhotoLibrary = smb
    override val trash: PhotoTrash = smb
    override val shareLister: ShareLister = transport
    override val folderLister: FolderLister = transport
    override val serverFinder: ServerFinder = run {
        // Looked up once a search; every address is then tried through the LAN itself, past a VPN.
        var lan: LocalLan? = null
        LanServerFinder(
            candidates = { localLan(context).also { lan = it }?.let { LanServerFinder.neighbours(it.address) }.orEmpty() },
            isServer = { address -> LanServerFinder.smbPortOpen(address, network = lan?.network) },
            nameOf = { address -> NetbiosName.query(address, network = lan?.network) ?: LanServerFinder.reverseName(address) },
        )
    }
    override val loader: PhotoLoader = AndroidPhotoLoader.create(context, library)
    override val frameSettings: FrameSettingsStore = FrameSettingsStore.create(context)
    override val listings = FolderListings(library)
    override val previews = FolderPreviews(listings)
    override val thumbnails: ThumbnailLoader = AndroidThumbnailLoader.create(context, library)
    override val updater = Updater(
        network = HttpUpdateNetwork(),
        apkCheck = PackageApkCheck(context),
        dir = updateDir(context),
        currentVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(),
        prefs = SharedUpdatePrefs(context.getSharedPreferences("updates", Context.MODE_PRIVATE)),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        io = Dispatchers.IO,
    )
}

class FotoLanApplication : Application() {
    val container: AppDependencies by lazy { AppContainer(this) }
}

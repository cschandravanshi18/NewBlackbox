package top.niunaijun.blackboxa.view.apps

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.databinding.FragmentAppsBinding
import top.niunaijun.blackboxa.view.main.MainActivity
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

class AppsFragment : Fragment() {

    private var _binding: FragmentAppsBinding? = null
    private val binding get() = _binding!!

    var userID: Int = 0
        private set

    private val installedList = mutableListOf<ApplicationInfo>()
    private lateinit var adapter: InstalledAppsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userID = arguments?.getInt(ARG_USER_ID, 0) ?: 0
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAppsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        adapter = InstalledAppsAdapter(
            items = installedList,
            onClick = { appInfo -> launchVirtualApp(appInfo.packageName) },
            onLongClick = { appInfo -> showAppOptionsDialog(appInfo) }
        )
        binding.recyclerView.layoutManager = GridLayoutManager(requireContext(), 4)
        binding.recyclerView.adapter = adapter
        refreshAppsList()
    }

    fun refreshAppsList() {
        if (!isAdded || _binding == null) return
        try {
            val apps = BlackBoxCore.getBPackageManager().getInstalledApplications(0, userID)
            installedList.clear()
            installedList.addAll(apps)
            adapter.notifyDataSetChanged()

            if (installedList.isEmpty()) {
                binding.stateView.showEmpty()
            } else {
                binding.stateView.showContent()
            }
        } catch (_: Throwable) {
            try {
                binding.stateView.showContent()
            } catch (_: Throwable) {
            }
        }
    }

    private fun resolveApkFile(source: String): File? {
        try {
            if (source.startsWith("content://") || source.startsWith("file://")) {
                val uri = Uri.parse(source)
                if ("file".equals(uri.scheme, ignoreCase = true) && uri.path != null) {
                    val f = File(uri.path!!)
                    if (f.exists() && f.length() > 0) return f
                }
                val ctx = requireContext()
                val outDir = File(ctx.cacheDir, "apk_imports")
                if (!outDir.exists()) outDir.mkdirs()
                val outFile = File(outDir, "import_${System.currentTimeMillis()}.apk")
                val input: InputStream? = ctx.contentResolver.openInputStream(uri)
                if (input != null) {
                    input.use { ins ->
                        FileOutputStream(outFile, false).use { outs ->
                            val buf = ByteArray(8192)
                            var len: Int
                            while (ins.read(buf).also { len = it } != -1) {
                                outs.write(buf, 0, len)
                            }
                            outs.flush()
                        }
                    }
                    if (outFile.exists() && outFile.length() > 0) {
                        return outFile
                    }
                }
            } else {
                val f = File(source)
                if (f.exists() && f.length() > 0) {
                    return f
                }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    fun installApk(source: String) {
        if (!isAdded) return
        Toast.makeText(requireContext(), "Installing app...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val apkFile: File? = resolveApkFile(source)
                if (apkFile == null) {
                    activity?.runOnUiThread {
                        if (isAdded) {
                            Toast.makeText(
                                requireContext(),
                                "Install failed: Cannot read APK from $source",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                    return@Thread
                }

                // IMPORTANT: Pass java.io.File (NOT String) so Kotlin calls installPackageAsUser(File, int)
                val result = BlackBoxCore.get().installPackageAsUser(apkFile, userID)
                activity?.runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    if (result.success) {
                        Toast.makeText(requireContext(), getString(R.string.install_success), Toast.LENGTH_SHORT).show()
                        (activity as? MainActivity)?.scanUser()
                        refreshAppsList()
                    } else {
                        Toast.makeText(requireContext(), "Install failed: ${result.msg}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Throwable) {
                activity?.runOnUiThread {
                    if (isAdded) {
                        Toast.makeText(requireContext(), "Install error: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    fun launchVirtualApp(packageName: String) {
        if (!isAdded) return
        try {
            val launchIntent: Intent? = BlackBoxCore.getBPackageManager().getLaunchIntentForPackage(packageName, userID)
            if (launchIntent != null) {
                BlackBoxCore.get().startActivity(launchIntent, userID)
            } else {
                Toast.makeText(requireContext(), getString(R.string.start_fail), Toast.LENGTH_SHORT).show()
            }
        } catch (e: Throwable) {
            Toast.makeText(requireContext(), "Launch error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showAppOptionsDialog(appInfo: ApplicationInfo) {
        if (!isAdded) return
        val pm = requireContext().packageManager
        val label = try {
            appInfo.loadLabel(pm)?.toString() ?: appInfo.packageName
        } catch (_: Throwable) {
            appInfo.packageName
        }
        val options = arrayOf(
            getString(R.string.app_stop),
            getString(R.string.app_clear),
            getString(R.string.app_remove)
        )
        AlertDialog.Builder(requireContext())
            .setTitle(label)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        BlackBoxCore.get().stopPackage(appInfo.packageName, userID)
                        Toast.makeText(requireContext(), getString(R.string.is_stop, label), Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        BlackBoxCore.get().clearPackage(appInfo.packageName, userID)
                        Toast.makeText(requireContext(), getString(R.string.clear_success), Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        BlackBoxCore.get().uninstallPackageAsUser(appInfo.packageName, userID)
                        Toast.makeText(requireContext(), getString(R.string.uninstall_success), Toast.LENGTH_SHORT).show()
                        refreshAppsList()
                    }
                }
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        refreshAppsList()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class InstalledAppsAdapter(
        private val items: List<ApplicationInfo>,
        private val onClick: (ApplicationInfo) -> Unit,
        private val onLongClick: (ApplicationInfo) -> Unit
    ) : RecyclerView.Adapter<InstalledAppsAdapter.AppVH>() {

        class AppVH(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.icon)
            val name: TextView = view.findViewById(R.id.name)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppVH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return AppVH(v)
        }

        override fun onBindViewHolder(holder: AppVH, position: Int) {
            val info = items[position]
            val pm = holder.itemView.context.packageManager
            try {
                holder.icon.setImageDrawable(info.loadIcon(pm))
            } catch (_: Throwable) {
            }
            holder.name.text = try {
                info.loadLabel(pm)?.toString() ?: info.packageName
            } catch (_: Throwable) {
                info.packageName
            }
            holder.itemView.setOnClickListener { onClick(info) }
            holder.itemView.setOnLongClickListener {
                onLongClick(info)
                true
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        private const val ARG_USER_ID = "arg_user_id"

        @JvmStatic
        fun newInstance(userId: Int): AppsFragment {
            return AppsFragment().apply {
                arguments = Bundle().apply {
                    putInt(ARG_USER_ID, userId)
                }
            }
        }
    }
}
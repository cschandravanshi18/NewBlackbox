package top.niunaijun.blackboxa.view.list

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.databinding.ActivityListBinding

class ListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private var userId: Int = 0
    private val allHostApps = mutableListOf<ApplicationInfo>()
    private val displayedApps = mutableListOf<ApplicationInfo>()
    private lateinit var adapter: HostAppsAdapter

    private val apkFilePicker =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                val resultIntent = Intent().apply {
                    putExtra("userID", userId)
                    putExtra("source", uri.toString())
                    data = uri
                }
                setResult(RESULT_OK, resultIntent)
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        userId = intent.getIntExtra("userID", 0)

        setSupportActionBar(binding.toolbarLayout.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.installed_app)

        adapter = HostAppsAdapter(displayedApps) { appInfo ->
            selectHostApp(appInfo)
        }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        setupSearchView()
        loadHostInstalledApps()
    }

    private fun setupSearchView() {
        try {
            binding.searchView.setOnQueryTextListener(object : com.ferfalk.simplesearchview.SimpleSearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String): Boolean {
                    filterApps(query)
                    return true
                }

                override fun onQueryTextChange(newText: String): Boolean {
                    filterApps(newText)
                    return true
                }

                override fun onQueryTextCleared(): Boolean {
                    filterApps("")
                    return true
                }
            })
        } catch (_: Throwable) {
        }
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase()
        displayedApps.clear()
        if (q.isEmpty()) {
            displayedApps.addAll(allHostApps)
        } else {
            val pm = packageManager
            allHostApps.forEach { info ->
                val label = try {
                    info.loadLabel(pm)?.toString()?.lowercase() ?: ""
                } catch (_: Throwable) {
                    ""
                }
                if (label.contains(q) || info.packageName.lowercase().contains(q)) {
                    displayedApps.add(info)
                }
            }
        }
        adapter.notifyDataSetChanged()
        updateEmptyState()
    }

    private fun loadHostInstalledApps() {
        try {
            val pm = packageManager
            val flags = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.GET_META_DATA
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_UNINSTALLED_PACKAGES or PackageManager.GET_META_DATA
            }

            val rawList = pm.getInstalledApplications(flags)
            val filtered = rawList.filter { info ->
                info.packageName != packageName &&
                    !info.packageName.startsWith("com.android.providers.") &&
                    !info.packageName.startsWith("com.android.internal.") &&
                    info.sourceDir != null &&
                    info.sourceDir.isNotEmpty()
            }.sortedBy { info ->
                try {
                    info.loadLabel(pm)?.toString()?.lowercase() ?: info.packageName.lowercase()
                } catch (_: Throwable) {
                    info.packageName.lowercase()
                }
            }

            allHostApps.clear()
            allHostApps.addAll(filtered)
            displayedApps.clear()
            displayedApps.addAll(filtered)
            adapter.notifyDataSetChanged()
            updateEmptyState()
        } catch (e: Throwable) {
            Toast.makeText(this, "Failed to load installed apps: ${e.message}", Toast.LENGTH_LONG).show()
            updateEmptyState()
        }
    }

    private fun updateEmptyState() {
        try {
            if (displayedApps.isEmpty()) {
                binding.stateView.showEmpty()
            } else {
                binding.stateView.showContent()
            }
        } catch (_: Throwable) {
        }
    }

    private fun selectHostApp(appInfo: ApplicationInfo) {
        val apkPath = appInfo.sourceDir
        if (apkPath.isNullOrEmpty()) {
            Toast.makeText(this, "APK path not found for ${appInfo.packageName}", Toast.LENGTH_SHORT).show()
            return
        }
        val resultIntent = Intent().apply {
            putExtra("userID", userId)
            putExtra("source", apkPath)
            putExtra("packageName", appInfo.packageName)
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        try {
            menuInflater.inflate(R.menu.menu_list, menu)
        } catch (_: Throwable) {
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                finish()
                return true
            }
            R.id.list_choose -> {
                try {
                    apkFilePicker.launch("application/vnd.android.package-archive")
                } catch (_: Throwable) {
                    apkFilePicker.launch("*/*")
                }
                return true
            }
            R.id.list_search -> {
                try {
                    binding.searchView.showSearch()
                } catch (_: Throwable) {
                }
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    private class HostAppsAdapter(
        private val items: List<ApplicationInfo>,
        private val onClick: (ApplicationInfo) -> Unit
    ) : RecyclerView.Adapter<HostAppsAdapter.HostAppVH>() {

        class HostAppVH(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.icon)
            val name: TextView = view.findViewById(R.id.name)
            val pkg: TextView = view.findViewById(R.id.packageName)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HostAppVH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return HostAppVH(v)
        }

        override fun onBindViewHolder(holder: HostAppVH, position: Int) {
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
            holder.pkg.text = info.packageName
            holder.itemView.setOnClickListener { onClick(info) }
        }

        override fun getItemCount(): Int = items.size
    }
}
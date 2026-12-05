package top.niunaijun.blackboxa.view.apps

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackboxa.databinding.FragmentAppsBinding

class AppsFragment : Fragment() {

    private var _binding: FragmentAppsBinding? = null
    private val binding get() = _binding!!
    private var currentUserId: Int = 0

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
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        showFloatButton(true)
        scanUser(currentUserId)
    }

    private fun showFloatButton(show: Boolean) {
        if (_binding == null) return
        try {
            binding.fabAdd.visibility = if (show) View.VISIBLE else View.GONE
        } catch (_: Throwable) {
        }
    }

    private fun scanUser(userId: Int) {
        currentUserId = userId
        if (!isAdded || _binding == null) return
        try {
            val installedApps = BlackBoxCore.getBPackageManager().getInstalledApplications(0, userId)
            Toast.makeText(
                requireContext(),
                "User $userId: ${installedApps.size} virtual app(s)",
                Toast.LENGTH_SHORT
            ).show()
        } catch (_: Throwable) {
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

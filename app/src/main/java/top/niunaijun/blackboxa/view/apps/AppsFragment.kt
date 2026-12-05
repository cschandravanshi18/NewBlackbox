package top.niunaijun.blackboxa.view.apps

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackboxa.databinding.FragmentAppsBinding
import top.niunaijun.blackboxa.view.main.MainActivity

class AppsFragment : Fragment() {

    private var _binding: FragmentAppsBinding? = null
    private val binding get() = _binding!!

    var userID: Int = 0
        private set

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
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        refreshAppsList()
    }

    fun refreshAppsList() {
        if (!isAdded || _binding == null) return
        try {
            val installed = BlackBoxCore.getBPackageManager().getInstalledApplications(0, userID)
            if (installed.isEmpty()) {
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

    fun installApk(source: String) {
        if (!isAdded) return
        try {
            val result = BlackBoxCore.get().installPackageAsUser(source, userID)
            if (result.success) {
                Toast.makeText(requireContext(), "Installed in User $userID", Toast.LENGTH_SHORT).show()
                (activity as? MainActivity)?.scanUser()
                refreshAppsList()
            } else {
                Toast.makeText(requireContext(), "Install failed: ${result.msg}", Toast.LENGTH_LONG).show()
            }
        } catch (e: Throwable) {
            Toast.makeText(requireContext(), "Install error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun launchVirtualApp(packageName: String) {
        if (!isAdded) return
        try {
            val launchIntent: Intent? = BlackBoxCore.getBPackageManager().getLaunchIntentForPackage(packageName, userID)
            if (launchIntent != null) {
                BlackBoxCore.get().startActivity(launchIntent, userID)
            } else {
                Toast.makeText(requireContext(), "Launch intent not found for $packageName", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Throwable) {
            Toast.makeText(requireContext(), "Launch error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshAppsList()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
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

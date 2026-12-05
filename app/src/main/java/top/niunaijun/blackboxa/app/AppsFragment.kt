package top.niunaijun.blackboxa.app

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackboxa.databinding.FragmentAppsBinding

class LegacyAppsFragment : Fragment() {

    private var _binding: FragmentAppsBinding? = null
    private val binding get() = _binding!!
    private var userID: Int = 0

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
        try {
            val installed = BlackBoxCore.getBPackageManager().getInstalledApplications(0, userID)
            Toast.makeText(requireContext(), "Apps: ${installed.size}", Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

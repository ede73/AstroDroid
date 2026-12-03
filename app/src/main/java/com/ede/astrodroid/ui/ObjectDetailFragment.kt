package com.ede.astrodroid.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.ede.astrodroid.databinding.FragmentObjectDetailBinding

/**
 * Catalog identity and current observing information for a selected sky object.
 */
class ObjectDetailFragment : Fragment() {

    private var _binding: FragmentObjectDetailBinding? = null

    // This property is only valid between onCreateView and
    // onDestroyView.
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentObjectDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val args = requireArguments()
        binding.textObjectKind.text = args.getString("kind", "Celestial object")
        binding.textObjectName.text = args.getString("name", "Sky object")
        binding.textObjectIdentifiers.text = args.getString("identifiers", "—")
        binding.textAltitudeAzimuth.text = String.format(
            "Altitude %s   ·   Azimuth %s",
            args.getString("altitude", "—"),
            args.getString("azimuth", "—"),
        )
        val magnitude = args.getString("magnitude", "—")
        binding.textMagnitude.text = "Visual magnitude $magnitude · ${magnitudeDescription(magnitude)}"
        binding.textEquatorialCoordinates.text = String.format(
            "Right ascension  %s\nDeclination  %s",
            args.getString("rightAscension", "—"),
            args.getString("declination", "—"),
        )
        binding.buttonBackToSky.setOnClickListener { findNavController().navigateUp() }
    }

    private fun magnitudeDescription(value: String): String {
        val magnitude = value.toFloatOrNull() ?: return "brightness unavailable"
        return when {
            magnitude <= 0f -> "very bright"
            magnitude <= 2f -> "bright"
            magnitude <= 5f -> "visible in a dark sky"
            else -> "faint"
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

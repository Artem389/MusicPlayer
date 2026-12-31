package com.artem389.musicplayer.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.artem389.musicplayer.BuildConfig;
import com.artem389.musicplayer.MusicPlayerApp;
import com.artem389.musicplayer.R;
import com.artem389.musicplayer.data.SettingsRepository;
import com.artem389.musicplayer.databinding.FragmentSettingsBinding;

public class SettingsFragment extends Fragment {
    private FragmentSettingsBinding binding;
    private SettingsRepository settingsRepository;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        binding = FragmentSettingsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        settingsRepository = ((MusicPlayerApp) requireActivity().getApplication())
                .getSettingsRepository();
        binding.ignoredExtensions.setText(settingsRepository.getIgnoredExtensionsCsv());
        binding.versionText.setText(getString(R.string.version_format, BuildConfig.VERSION_NAME));

        binding.saveButton.setOnClickListener(v -> {
            String raw = binding.ignoredExtensions.getText() == null
                    ? ""
                    : binding.ignoredExtensions.getText().toString();
            settingsRepository.setIgnoredExtensions(raw);
            Toast.makeText(requireContext(), R.string.saved, Toast.LENGTH_SHORT).show();
            new ViewModelProvider(requireActivity()).get(LibraryViewModel.class).scan();
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

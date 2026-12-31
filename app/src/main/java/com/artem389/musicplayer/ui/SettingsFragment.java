package com.artem389.musicplayer.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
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
    private static final int[] NOTIFICATION_TIMEOUTS = {0, 1, 5, 15, 30, 60};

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
        setupNotificationTimeout();

        binding.saveButton.setOnClickListener(v -> {
            String raw = binding.ignoredExtensions.getText() == null
                    ? ""
                    : binding.ignoredExtensions.getText().toString();
            settingsRepository.setIgnoredExtensions(raw);
            Toast.makeText(requireContext(), R.string.saved, Toast.LENGTH_SHORT).show();
            new ViewModelProvider(requireActivity()).get(LibraryViewModel.class).scan();
        });
    }

    private void setupNotificationTimeout() {
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(
                requireContext(),
                R.array.notification_timeout_labels,
                android.R.layout.simple_spinner_item
        );
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        binding.notificationTimeout.setAdapter(adapter);

        int currentMinutes = settingsRepository.getNotificationTimeoutMinutes();
        int selectedIndex = 0;
        for (int i = 0; i < NOTIFICATION_TIMEOUTS.length; i++) {
            if (NOTIFICATION_TIMEOUTS[i] == currentMinutes) {
                selectedIndex = i;
                break;
            }
        }
        binding.notificationTimeout.setSelection(selectedIndex, false);
        binding.notificationTimeout.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < NOTIFICATION_TIMEOUTS.length) {
                    settingsRepository.setNotificationTimeoutMinutes(
                            NOTIFICATION_TIMEOUTS[position]
                    );
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

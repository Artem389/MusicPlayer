package com.artem389.musicplayer.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.artem389.musicplayer.R;
import com.artem389.musicplayer.databinding.FragmentPlaylistsBinding;

public class PlaylistsFragment extends Fragment {
    private FragmentPlaylistsBinding binding;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        binding = FragmentPlaylistsBinding.inflate(inflater, container, false);
        binding.toolbar.setTitle(R.string.nav_playlists);
        return binding.getRoot();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

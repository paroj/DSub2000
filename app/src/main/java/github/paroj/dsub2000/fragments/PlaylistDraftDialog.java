package github.paroj.dsub2000.fragments;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.domain.MusicDirectory.Entry;
import github.paroj.dsub2000.domain.Playlist;
import github.paroj.dsub2000.domain.ServerInfo;
import github.paroj.dsub2000.service.DownloadService;
import github.paroj.dsub2000.service.MusicService;
import github.paroj.dsub2000.service.MusicServiceFactory;
import github.paroj.dsub2000.util.SilentBackgroundTask;
import github.paroj.dsub2000.util.UserUtil;
import github.paroj.dsub2000.util.Util;

/** Retain large playlists across rotation without putting track lists into saved state. */
public class PlaylistDraftDialog extends DialogFragment {
    private List<Entry> initial;

    static void create(SubsonicFragment parent, List<Entry> tracks, boolean useQueue) {
        PlaylistDraftDialog dialog = new PlaylistDraftDialog();
        dialog.initial = new ArrayList<>(tracks);
        Bundle args = new Bundle();
        args.putBoolean("useQueue", useQueue);
        dialog.setArguments(args);
        dialog.show(parent.getChildFragmentManager(), "createPlaylist");
    }

    @Override
    public AlertDialog onCreateDialog(Bundle state) {
        Draft draft = new ViewModelProvider(this).get(Draft.class);
        if (initial != null) {
            draft.tracks = initial;
            initial = null;
            draft.useQueue = requireArguments().getBoolean("useQueue");
            DownloadService service = draft.useQueue ? parent().getDownloadService() : null;
            if (service != null) {
                draft.suggestion = service.getSuggestedPlaylistName();
                draft.suggestedId = service.getSuggestedPlaylistId();
            }
        }
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext());
        if (draft.tracks == null) {
            // A process restart lost the snapshot. Never save a replacement from the current queue.
            return builder.setMessage(R.string.load_failed).setPositiveButton(R.string.common_ok, null).create();
        }
        View layout = View.inflate(builder.getContext(), R.layout.save_playlist, null);
        EditText nameField = layout.findViewById(R.id.save_playlist_name);
        MaterialSwitch overwrite = layout.findViewById(R.id.save_playlist_overwrite);
        String suggestion = draft.suggestion;
        nameField.setText(suggestion == null ? new SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new Date()) : suggestion);
        nameField.selectAll();
        boolean canReplace = draft.useQueue && ServerInfo.checkServerVersion(requireContext(), "1.8.0");
        overwrite.setVisibility(canReplace ? View.VISIBLE : View.GONE);
        overwrite.setChecked(canReplace && draft.suggestedId != null && suggestion != null);
        nameField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                // Changing the name should never select a different overwrite target implicitly.
                overwrite.setChecked(false);
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });

        AlertDialog dialog = builder.setTitle(R.string.download_playlist_title)
                .setView(layout)
                .setPositiveButton(R.string.common_save, null)
                .setNegativeButton(R.string.common_cancel, null)
                .create();
        dialog.setOnShowListener(ignored -> bindSave(dialog, nameField, overwrite, draft));
        return dialog;
    }

    private void bindSave(AlertDialog dialog, EditText nameField, MaterialSwitch overwrite, Draft draft) {
        dialog.setOnShowListener(null);
        Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        save.setOnClickListener(v -> {
            String name = nameField.getText().toString().trim();
            if (name.isEmpty()) {
                nameField.setError(getString(R.string.server_required));
                nameField.requestFocus();
                return;
            }
            draft.save(requireContext().getApplicationContext(), name, overwrite.isChecked(),
                    draft.useQueue ? parent().getDownloadService() : null);
        });
        draft.status.observe(this, status -> {
            boolean busy = status == Status.SAVING;
            setCancelable(!busy);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!busy);
            save.setEnabled(!busy);
            nameField.setEnabled(!busy);
            overwrite.setEnabled(!busy);
            if (status == Status.SAVED) {
                Util.toast(requireContext(), R.string.download_playlist_done);
                dismiss();
            } else if (status == Status.DUPLICATE) {
                nameField.setError(getString(R.string.download_playlist_name_in_used));
                nameField.requestFocus();
            } else if (status == Status.FAILED) {
                Util.toast(requireContext(), getString(R.string.download_playlist_error) + " " + draft.error);
            }
        });
    }

    private SubsonicFragment parent() {
        return (SubsonicFragment) requireParentFragment();
    }

    private enum Status { SAVING, SAVED, DUPLICATE, FAILED }

    public static class Draft extends ViewModel {
        List<Entry> tracks;
        boolean useQueue;
        String suggestedId, suggestion, error;
        final MutableLiveData<Status> status = new MutableLiveData<>();

        void save(Context context, String name, boolean replace, DownloadService service) {
            if (status.getValue() == Status.SAVING) return;
            status.setValue(Status.SAVING);
            new SilentBackgroundTask<Boolean>(context) {
                @Override
                protected Boolean doInBackground() throws Throwable {
                    MusicService music = MusicServiceFactory.getMusicService(context);
                    String owner = UserUtil.getCurrentUsername(context);
                    Playlist existing = null;
                    for (Playlist playlist : music.getPlaylists(true, context, null)) {
                        if (owner != null && owner.equals(playlist.getOwner()) && name.equals(playlist.getName())) {
                            existing = playlist;
                            if (playlist.getId().equals(suggestedId)) break;
                        }
                    }
                    if (existing != null && !replace) return false;
                    String id = existing == null
                            ? music.createPlaylist(null, name, tracks, context, null)
                            : music.overwritePlaylist(existing.getId(), name, tracks, context, null);
                    if (service != null) service.setSuggestedPlaylistName(name, id);
                    return true;
                }

                @Override
                protected void done(Boolean saved) {
                    status.setValue(saved ? Status.SAVED : Status.DUPLICATE);
                }

                @Override
                protected void error(Throwable failure) {
                    error = getErrorMessage(failure);
                    status.setValue(Status.FAILED);
                }
            }.execute();
        }
    }
}

package github.paroj.dsub2000.fragments;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.NumberFormat;

import github.paroj.dsub2000.BuildConfig;
import github.paroj.dsub2000.R;
import github.paroj.dsub2000.donation.DonationController;
import github.paroj.dsub2000.donation.DonationProvider;
import github.paroj.dsub2000.service.DownloadService;
import github.paroj.dsub2000.util.Util;
import github.paroj.dsub2000.view.ChangeLog;
import github.paroj.dsub2000.viewmodel.AboutStorageViewModel;

public class AboutDialog extends DialogFragment {
    static final String EMAIL = "play.dsub2000@gmail.com";

    private DonationController donation;

    @Override
    public AlertDialog onCreateDialog(Bundle state) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext());
        if (getResources().getConfiguration().screenHeightDp < 480) {
            int inset = Math.round(8 * getResources().getDisplayMetrics().density);
            builder.setBackgroundInsetTop(inset).setBackgroundInsetBottom(inset);
        }
        View content = View.inflate(builder.getContext(), R.layout.about_dialog, null);
        ViewCompat.setAccessibilityPaneTitle(content, getString(R.string.menu_about));
        content.findViewById(R.id.about_close).setOnClickListener(v -> dismiss());
        arrangeColumns(content.findViewById(R.id.about_columns));
        TextView version = content.findViewById(R.id.about_version);
        version.setText(getString(R.string.changelog_version_format, BuildConfig.VERSION_NAME));
        TextView email = content.findViewById(R.id.about_contact);
        Configuration config = getResources().getConfiguration();
        if (config.fontScale > 1.2f || config.screenWidthDp < 360) {
            email.setText(R.string.about_contact_label);
        } else {
            email.setText(EMAIL);
        }
        email.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", EMAIL, null)));
            } catch (ActivityNotFoundException e) {
                copyAddress();
            }
        });
        email.setOnLongClickListener(v -> {
            copyAddress();
            return true;
        });
        content.findViewById(R.id.about_faq).setOnClickListener(v ->
                new FaqDialog().show(getChildFragmentManager(), "faq"));
        content.findViewById(R.id.about_changelog).setOnClickListener(v ->
                new NotesDialog().show(getChildFragmentManager(), "changelog"));
        content.findViewById(R.id.about_log).setOnClickListener(v ->
                ((MainFragment) requireParentFragment()).getLogs());
        TextView usb = content.findViewById(R.id.about_usb);
        DownloadService service = DownloadService.getInstance();
        usb.setText(service == null ? getString(R.string.details_usb_audio_idle) : service.getUsbAudioStatus());
        donation = DonationProvider.create(requireContext());
        donation.attach(requireActivity(), content.findViewById(R.id.about_donation));
        bindStorage(content);
        return builder.setView(content).create();
    }

    @Override
    public void onDestroyView() {
        if (donation != null) donation.detach();
        super.onDestroyView();
    }

    private void copyAddress() {
        ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.details_email), EMAIL));
        if (Build.VERSION.SDK_INT < 33) Util.toast(requireContext(), R.string.about_copied);
    }

    private boolean useColumns() {
        Configuration config = getResources().getConfiguration();
        return config.screenWidthDp >= 720 && config.fontScale <= 1.2f;
    }

    private void arrangeColumns(LinearLayout columns) {
        Configuration config = getResources().getConfiguration();
        if (config.screenWidthDp < 360 || config.fontScale > 1.3f) {
            LinearLayout identity = columns.findViewById(R.id.about_identity);
            identity.setOrientation(LinearLayout.VERTICAL);
            identity.setPaddingRelative(0, 0, 0, 0);
            identity.getChildAt(1).setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (!useColumns()) return;
        columns.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < columns.getChildCount(); i++) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) params.setMarginStart(columns.getPaddingLeft());
            columns.getChildAt(i).setLayoutParams(params);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        if (useColumns()) {
            int width = Math.round(760 * getResources().getDisplayMetrics().density);
            requireDialog().getWindow().setLayout(Math.min(width, getResources().getDisplayMetrics().widthPixels),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private void bindStorage(View content) {
        AboutStorageViewModel model = new ViewModelProvider(this).get(AboutStorageViewModel.class);
        View progress = content.findViewById(R.id.about_progress);
        View error = content.findViewById(R.id.about_storage_error);
        View rows = content.findViewById(R.id.about_storage_rows);
        content.findViewById(R.id.about_retry).setOnClickListener(v -> {
            error.setVisibility(View.GONE);
            progress.setVisibility(View.VISIBLE);
            model.load();
        });
        model.storage().observe(this, data -> {
            progress.setVisibility(View.GONE);
            if (data == null) {
                error.setVisibility(View.VISIBLE);
                return;
            }
            Context context = content.getContext();
            NumberFormat count = NumberFormat.getIntegerInstance();
            metric(rows, R.id.about_used, R.string.details_used_space, Util.formatLocalizedBytes(data.usedBytes, context));
            metric(rows, R.id.about_limit, R.string.about_limit, data.formatLimit(context));
            metric(rows, R.id.about_files, R.string.details_files_cached, count.format(data.files));
            metric(rows, R.id.about_kept, R.string.details_files_permanent, count.format(data.kept));
            metric(rows, R.id.about_free, R.string.details_available_space, getString(R.string.details_of,
                    Util.formatLocalizedBytes(data.availableBytes, context), Util.formatLocalizedBytes(data.totalBytes, context)));
            rows.setVisibility(View.VISIBLE);
        });
    }

    private void metric(View rows, int id, int label, String value) {
        LinearLayout row = rows.findViewById(id);
        TextView name = row.findViewById(R.id.detail_name);
        TextView number = row.findViewById(R.id.detail_value);
        name.setText(label);
        number.setText(value);
        ViewCompat.setScreenReaderFocusable(row, true);
        Configuration config = getResources().getConfiguration();
        if (config.fontScale > 1.2f || (id == R.id.about_free && config.screenWidthDp < 400)) {
            row.setOrientation(LinearLayout.VERTICAL);
            name.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            number.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            // Reserve room for the optional support action while keeping values aligned.
            int padding = Math.round(2 * getResources().getDisplayMetrics().density);
            row.setPadding(0, padding, 0, padding);
        }
    }

    public static class FaqDialog extends DialogFragment {
        @Override
        public AlertDialog onCreateDialog(Bundle state) {
            AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.main_faq_title)
                    .setMessage(Html.fromHtml(getString(R.string.main_faq_text), Html.FROM_HTML_MODE_LEGACY))
                    .setPositiveButton(R.string.common_close, null)
                    .create();
            dialog.setOnShowListener(ignored -> {
                TextView text = dialog.findViewById(android.R.id.message);
                text.setMovementMethod(LinkMovementMethod.getInstance());
            });
            return dialog;
        }
    }

    public static class NotesDialog extends DialogFragment {
        @Override
        public AlertDialog onCreateDialog(Bundle state) {
            Context context = requireContext();
            return new ChangeLog(context, Util.getPreferences(context)).getNotesDialog();
        }
    }
}

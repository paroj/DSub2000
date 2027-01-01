package github.paroj.dsub2000.fragments;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.divider.MaterialDivider;

import java.util.ArrayList;
import java.util.List;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.util.Util;

public class DetailsDialog extends DialogFragment {
    static void show(Fragment owner, @StringRes int title, List<Integer> headers,
                     List<String> values, int... sectionStarts) {
        Bundle args = new Bundle();
        args.putInt("title", title);
        args.putIntegerArrayList("headers", new ArrayList<>(headers));
        args.putStringArrayList("values", new ArrayList<>(values));
        args.putIntArray("sections", sectionStarts);
        DetailsDialog dialog = new DetailsDialog();
        dialog.setArguments(args);
        dialog.show(owner.getChildFragmentManager(), "details");
    }

    @Override
    public AlertDialog onCreateDialog(Bundle state) {
        Bundle args = requireArguments();
        List<Integer> headers = args.getIntegerArrayList("headers");
        List<String> values = args.getStringArrayList("values");
        int[] sections = args.getIntArray("sections");

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext());
        LayoutInflater inflater = LayoutInflater.from(builder.getContext());
        View content = inflater.inflate(R.layout.details_dialog, null);
        LinearLayout rows = content.findViewById(R.id.detail_rows);
        for (int i = 0; i < headers.size(); i++) {
            for (int start : sections) {
                if (i > 0 && i == start) {
                    rows.addView(new MaterialDivider(builder.getContext()));
                    break;
                }
            }

            View row = inflater.inflate(R.layout.details_item, rows, false);
            TextView label = row.findViewById(R.id.detail_name);
            TextView value = row.findViewById(R.id.detail_value);
            label.setText(headers.get(i));
            value.setText(values.get(i));
            row.setOnLongClickListener(v -> {
                ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
                clipboard.setPrimaryClip(ClipData.newPlainText(label.getText(), value.getText()));
                if (Build.VERSION.SDK_INT < 33) {
                    Util.toast(requireContext(), "Copied " + label.getText() + " to clipboard");
                }
                return true;
            });
            rows.addView(row);
        }
        return builder.setTitle(args.getInt("title")).setView(content)
                .setPositiveButton(R.string.common_close, null).create();
    }
}

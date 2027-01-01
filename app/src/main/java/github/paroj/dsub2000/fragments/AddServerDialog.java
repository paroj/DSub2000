package github.paroj.dsub2000.fragments;

import android.app.Dialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;

import java.net.URI;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.domain.ServerTestContext;
import github.paroj.dsub2000.service.RESTMusicService;
import github.paroj.dsub2000.service.parser.SubsonicRESTException;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.KeyStoreUtil;
import github.paroj.dsub2000.util.Util;

public class AddServerDialog extends DialogFragment {
	public static final String RESULT = "addServer";
	private EditText address, username, password, name, local, ssid;
	private CompoundButton basic, insecure, tags, sync;
	private Button more, test;
	private View advanced;
	private TextView status;
	private int revision;

	@NonNull
	@Override
	public Dialog onCreateDialog(Bundle state) {
		MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext());
		View form = View.inflate(builder.getContext(), R.layout.add_server, null);
		address = form.findViewById(R.id.server_address);
		username = form.findViewById(R.id.server_user);
		password = form.findViewById(R.id.server_password);
		name = form.findViewById(R.id.server_name);
		local = form.findViewById(R.id.server_local);
		ssid = form.findViewById(R.id.server_ssid);
		basic = form.findViewById(R.id.server_basic);
		insecure = form.findViewById(R.id.server_insecure);
		tags = form.findViewById(R.id.server_tags);
		sync = form.findViewById(R.id.server_sync);
		advanced = form.findViewById(R.id.server_advanced);
		more = form.findViewById(R.id.server_more);
		test = form.findViewById(R.id.server_test);
		status = form.findViewById(R.id.server_status);

		expand(state != null && state.getBoolean("expanded"));
		more.setOnClickListener(v -> expand(!advanced.isShown()));
		test.setOnClickListener(v -> submit(false));
		for (EditText field : new EditText[]{address, username, password, local, ssid}) {
			field.addTextChangedListener(new TextWatcher() {
				@Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
				@Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
				@Override public void afterTextChanged(Editable s) {
					error(field, 0);
					resetTest();
				}
			});
		}
		basic.setOnCheckedChangeListener((button, checked) -> resetTest());
		insecure.setOnCheckedChangeListener((button, checked) -> {
			error(address, 0);
			error(local, 0);
			resetTest();
		});
		return builder.setTitle(R.string.settings_servers_add)
				.setView(form)
				.setNegativeButton(android.R.string.cancel, null)
				.setPositiveButton(R.string.common_save, null)
				.create();
	}

	@Override
	public void onStart() {
		super.onStart();
		((AlertDialog) requireDialog()).getButton(AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(v -> submit(true));
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle out) {
		super.onSaveInstanceState(out);
		out.putBoolean("expanded", advanced.getVisibility() == View.VISIBLE);
	}

	private void expand(boolean open) {
		advanced.setVisibility(open ? View.VISIBLE : View.GONE);
		more.setText(open ? R.string.server_hide_advanced : R.string.server_advanced);
	}

	private void resetTest() {
		revision++;
		status.setVisibility(View.GONE);
		test.setEnabled(true);
	}

	private void showStatus(int message) {
		status.setText(message);
		status.setVisibility(View.VISIBLE);
		status.post(() -> status.requestRectangleOnScreen(new android.graphics.Rect(0, 0, status.getWidth(), status.getHeight())));
	}

	private void error(EditText field, int message) {
		View parent = field;
		while (!(parent instanceof TextInputLayout)) parent = (View) parent.getParent();
		TextInputLayout layout = (TextInputLayout) parent;
		layout.setError(message == 0 ? null : getString(message));
		if (message != 0) {
			if (field == local) expand(true);
			field.requestFocus();
		}
	}

	private URI validate(EditText field) {
		String value = field.getText().toString().trim();
		if (!value.contains("://")) value = "https://" + value;
		try {
			URI uri = URI.create(value);
			boolean http = "http".equals(uri.getScheme());
			if ((http || "https".equals(uri.getScheme())) && uri.getHost() != null
					&& uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null
					&& uri.getPort() != 0 && uri.getPort() <= 65535) {
				if (!http || insecure.isChecked()) return uri;
				error(field, R.string.server_require_https);
				return null;
			}
		} catch (IllegalArgumentException ignored) {
			// Malformed URI.
		}
		error(field, R.string.settings_invalid_url);
		return null;
	}

	private void submit(boolean save) {
		URI url = validate(address);
		if (url == null) return;
		String user = username.getText().toString();
		if (user.isEmpty() || !user.equals(user.trim())) {
			error(username, R.string.settings_invalid_username);
			return;
		}
		String secret = password.getText().toString();
		if (secret.isEmpty()) {
			error(password, R.string.server_required);
			return;
		}
		String internal = local.getText().toString().trim();
		if (!internal.isEmpty()) {
			URI localUrl = validate(local);
			if (localUrl == null) return;
			internal = localUrl.toString();
		}

		ServerTestContext draft = save ? null : new ServerTestContext(requireContext());
		SharedPreferences prefs = Util.getPreferences(save ? requireContext() : draft);
		int id = save ? prefs.getInt(Constants.PREFERENCES_KEY_SERVER_COUNT, 1) + 1 : 1;
		String stored = save ? KeyStoreUtil.encrypt(secret) : secret;
		if (stored == null) {
			showStatus(R.string.server_save_error);
			return;
		}
		String label = name.getText().toString().trim();
		prefs.edit()
				.putInt(Constants.PREFERENCES_KEY_SERVER_COUNT, id)
				.putString(Constants.PREFERENCES_KEY_SERVER_NAME + id, label.isEmpty() ? url.getHost() : label)
				.putString(Constants.PREFERENCES_KEY_SERVER_URL + id, url.toString())
				.putString(Constants.PREFERENCES_KEY_USERNAME + id, user)
				.putString(Constants.PREFERENCES_KEY_PASSWORD + id, stored)
				.putBoolean(Constants.PREFERENCES_KEY_ENCRYPTED_PASSWORD + id, save)
				.putString(Constants.PREFERENCES_KEY_SERVER_INTERNAL_URL + id, internal)
				.putString(Constants.PREFERENCES_KEY_SERVER_LOCAL_NETWORK_SSID + id, ssid.getText().toString().trim())
				.putBoolean(Constants.PREFERENCES_KEY_BROWSE_TAGS + id, tags.isChecked())
				.putBoolean(Constants.PREFERENCES_KEY_SERVER_SYNC + id, sync.isChecked())
				.putBoolean(Constants.PREFERENCES_KEY_SERVER_AUTHHEADER + id, basic.isChecked())
				.putBoolean(Constants.PREFERENCES_KEY_SERVER_ALLOW_INSECURE + id, insecure.isChecked())
				.remove(Constants.PREFERENCES_KEY_MUSIC_FOLDER_ID + id)
				.apply();

		if (!save) {
			ping(draft);
			return;
		}
		Bundle result = new Bundle();
		result.putInt(Constants.PREFERENCES_KEY_SERVER_INSTANCE, id);
		getParentFragmentManager().setFragmentResult(RESULT, result);
		dismiss();
	}

	private void ping(ServerTestContext draft) {
		test.setEnabled(false);
		showStatus(R.string.settings_testing_connection);
		int request = ++revision;
		View owner = test;
		new Thread(() -> {
			int result = checkConnection(draft);
			owner.post(() -> {
				if (isAdded() && owner == test && request == revision) {
					test.setEnabled(true);
					showStatus(result);
				}
			});
		}, "server-ping").start();
	}

	private static int checkConnection(ServerTestContext draft) {
		try {
			new RESTMusicService().ping(draft, null);
			return R.string.settings_testing_ok;
		} catch (SubsonicRESTException e) {
			return switch (e.getCode()) {
				case 40 -> R.string.server_login_failed;
				case 42 -> R.string.parser_auth_mechanism_unsupported;
				case 43 -> R.string.parser_auth_conflict;
				case 44 -> R.string.parser_invalid_api_key;
				default -> R.string.settings_connection_failure;
			};
		} catch (Exception e) {
			return R.string.server_unreachable;
		}
	}
}

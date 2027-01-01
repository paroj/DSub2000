/*
 This file is part of Subsonic.

 Subsonic is free software: you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation, either version 3 of the License, or
 (at your option) any later version.

 Subsonic is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.

 You should have received a copy of the GNU General Public License
 along with Subsonic.  If not, see <http://www.gnu.org/licenses/>.

 Copyright 2009 (C) Sindre Mehus
 */
package github.paroj.dsub2000.activity;

import android.os.Bundle;

import androidx.activity.OnBackPressedCallback;

import github.paroj.dsub2000.fragments.SubsonicFragment;
import github.paroj.dsub2000.R;
import github.paroj.dsub2000.fragments.PreferenceCompatFragment;
import github.paroj.dsub2000.fragments.SettingsFragment;
import github.paroj.dsub2000.util.Constants;

public class SettingsActivity extends SubsonicActivity {
	// Leave system back-to-home and cross-activity gestures to Android at the root.
	private final OnBackPressedCallback settingsBack = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
			removeCurrent();
		}
	};

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		lastSelectedPosition = R.id.drawer_settings;
		setContentView(R.layout.settings_activity);

		if (savedInstanceState == null) {
			PreferenceCompatFragment fragment = new SettingsFragment();
			Bundle args = new Bundle();
			args.putInt(Constants.INTENT_EXTRA_FRAGMENT_TYPE, R.xml.settings);

			fragment.setArguments(args);
			fragment.setRetainInstance(true);

			currentFragment = fragment;
			currentFragment.setPrimaryFragment(true);
			getSupportFragmentManager().beginTransaction().add(R.id.fragment_container, currentFragment, currentFragment.getSupportTag() + "").commit();
		}

		setUpMainToolbar();

		getOnBackPressedDispatcher().addCallback(this, settingsBack);
	}

	@Override
	public void onRestoreInstanceState(Bundle state) {
		super.onRestoreInstanceState(state);
		settingsBack.setEnabled(!backStack.isEmpty());
	}

	@Override
	public void replaceFragment(SubsonicFragment fragment, int tag, boolean replaceCurrent) {
		super.replaceFragment(fragment, tag, replaceCurrent);
		settingsBack.setEnabled(!backStack.isEmpty());
	}

	@Override
	public void removeCurrent() {
		super.removeCurrent();
		settingsBack.setEnabled(!backStack.isEmpty());
	}
}

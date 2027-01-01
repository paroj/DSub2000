/*
	This file is part of Subsonic.
	Subsonic is free software: you can redistribute it and/or modify
	it under the terms of the GNU General Public License as published by
	the Free Software Foundation, either version 3 of the License, or
	(at your option) any later version.
	Subsonic is distributed in the hope that it will be useful,
	but WITHOUT ANY WARRANTY; without even the implied warranty of
	MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
	GNU General Public License for more details.
	You should have received a copy of the GNU General Public License
	along with Subsonic. If not, see <http://www.gnu.org/licenses/>.
	Copyright 2015 (C) Scott Jackson
*/

package github.paroj.dsub2000.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Menu;
import android.view.MenuItem;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.domain.ServerInfo;
import github.paroj.dsub2000.view.AlbumView;
import github.paroj.dsub2000.view.ArtistEntryView;
import github.paroj.dsub2000.view.ArtistView;
import github.paroj.dsub2000.view.SongView;
import github.paroj.dsub2000.view.UpdateView;

public final class MenuUtil {

	public static boolean updateDownloadActions(Menu menu, SongView song) {
		boolean changed = setVisible(menu, R.id.menu_download, song == null || !song.isWorkDone());
		changed |= setVisible(menu, R.id.menu_cache, song == null || !song.isSaved());
		changed |= setVisible(menu, R.id.menu_delete, song == null || song.isWorkDone());
		return changed;
	}

	private static boolean setVisible(Menu menu, int id, boolean visible) {
		MenuItem item = menu.findItem(id);
		if (item == null || item.isVisible() == visible) return false;
		item.setVisible(visible);
		return true;
	}

	public static void hideMenuItems(Context context, Menu menu, UpdateView updateView) {
		if(!ServerInfo.checkServerVersion(context, "1.8")) {
			menu.setGroupVisible(R.id.server_1_8, false);
			menu.setGroupVisible(R.id.hide_star, false);
		}
		if(!ServerInfo.checkServerVersion(context, "1.9")) {
			menu.setGroupVisible(R.id.server_1_9, false);
		}
		if(!ServerInfo.checkServerVersion(context, "1.10.1")) {
			menu.setGroupVisible(R.id.server_1_10, false);
		}

		SharedPreferences prefs = Util.getPreferences(context);
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_PLAY_NOW, true)) {
			menu.setGroupVisible(R.id.hide_play_now, false);
		}
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_PLAY_SHUFFLED, true)) {
			menu.setGroupVisible(R.id.hide_play_shuffled, false);
		}
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_PLAY_NEXT, false)) {
			menu.setGroupVisible(R.id.hide_play_next, false);
		}
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_PLAY_LAST, true)) {
			menu.setGroupVisible(R.id.hide_play_last, false);
		}
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_DOWNLOAD, true)) {
			menu.setGroupVisible(R.id.hide_download, false);
		}
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_PIN, true)) {
			menu.setGroupVisible(R.id.hide_pin, false);
		}
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_DELETE, true)) {
			menu.setGroupVisible(R.id.hide_delete, false);
		}
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_STAR, true)) {
			menu.setGroupVisible(R.id.hide_star, false);
		}
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_SHARED, true) || !UserUtil.canShare()) {
			menu.setGroupVisible(R.id.hide_share, false);
		}
		if(!prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_RATING, true)) {
			menu.setGroupVisible(R.id.hide_rating, false);
		}

		if(!Util.isOffline(context)) {
			// If we are looking at a standard song view, use the state cached by the background refresh
			// instead of stat-ing the files here on the UI thread
			if (updateView instanceof SongView song) {
				if (song.isWorkDone()) menu.setGroupVisible(R.id.hide_download, false);
				else menu.setGroupVisible(R.id.hide_delete, false);
				if (song.isSaved()) menu.setGroupVisible(R.id.hide_pin, false);
			}
			// Apply similar logic to album views, using the directory state
			// cached by the background refresh instead of stat-ing here
			else if(updateView instanceof AlbumView || updateView instanceof ArtistView || updateView instanceof ArtistEntryView) {
				if(!updateView.fileExists()) {
					menu.setGroupVisible(R.id.hide_delete, false);
				}
			}
		}
	}
}

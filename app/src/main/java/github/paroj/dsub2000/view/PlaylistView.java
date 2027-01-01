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
package github.paroj.dsub2000.view;

import android.content.Context;
import android.view.LayoutInflater;
import android.widget.ImageView;
import android.widget.TextView;
import github.paroj.dsub2000.R;
import github.paroj.dsub2000.domain.Playlist;
import github.paroj.dsub2000.util.ImageLoader;
import github.paroj.dsub2000.util.SyncUtil;

/**
 * Used to display albums in a {@code ListView}.
 *
 * @author Sindre Mehus
 */
public class PlaylistView extends UpdateView<Playlist> {
	private static final String TAG = PlaylistView.class.getSimpleName();

	private TextView titleView;
	private ImageLoader imageLoader;

	public PlaylistView(Context context, ImageLoader imageLoader, boolean largeCell) {
		super(context);
		LayoutInflater.from(context).inflate(largeCell ? R.layout.basic_cell_item : R.layout.basic_art_item, this, true);

		coverArtView = findViewById(R.id.item_art);
		coverArtView.setClipToOutline(true);
		titleView = (TextView) findViewById(R.id.item_name);
		moreButton = (ImageView) findViewById(R.id.item_more);

		this.imageLoader = imageLoader;
	}

	protected void setObjectImpl(Playlist playlist) {
		titleView.setText(playlist.getName());
		TextView subtitle = findViewById(R.id.item_subtitle);
		String detail = playlist.getOwner();
		try {
			int count = Integer.parseInt(playlist.getSongCount());
			detail = getResources().getQuantityString(R.plurals.select_album_n_songs, count, count);
		} catch (NumberFormatException ignored) {
			// Some servers do not report the number of tracks.
		}
		if (playlist.getDuration() != null && playlist.getDuration() > 0) {
			String duration = github.paroj.dsub2000.util.Util.formatDuration(playlist.getDuration());
			detail = android.text.TextUtils.isEmpty(detail) ? duration : getResources().getString(R.string.playlist_summary, detail, duration);
		}
		subtitle.setText(detail);
		subtitle.setVisibility(subtitle.length() == 0 ? GONE : VISIBLE);
		imageTask = imageLoader.loadImage(coverArtView, playlist, false, true);
	}

	public void onUpdateImageView() {
		imageTask = imageLoader.loadImage(coverArtView, item, false, true);
	}

	@Override
	protected void updateBackground() {
		pinned = SyncUtil.isSyncedPlaylist(context, item.getId());
	}
}

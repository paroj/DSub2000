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
	Copyright 2016 (C) Scott Jackson
*/
package github.paroj.dsub2000.view;

import android.content.Context;
import android.view.LayoutInflater;
import android.widget.ImageView;
import android.widget.TextView;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.domain.InternetRadioStation;
import github.paroj.dsub2000.util.ImageLoader;

public class InternetRadioStationView extends UpdateView<InternetRadioStation> {
	private TextView titleView;
	private ImageLoader imageLoader;

	public InternetRadioStationView(Context context) {
		this(context, null);
	}

	public InternetRadioStationView(Context context, ImageLoader imageLoader) {
		super(context);

		this.imageLoader = imageLoader;
		if(imageLoader != null) {
			LayoutInflater.from(context).inflate(R.layout.basic_art_item, this, true);
		} else {
			LayoutInflater.from(context).inflate(R.layout.basic_art_item, this, true);
		}

		titleView = (TextView) findViewById(R.id.item_name);
		moreButton = (ImageView) findViewById(R.id.item_more);
		coverArtView = findViewById(R.id.item_art);
		coverArtView.setClipToOutline(true);

	}

	protected void setObjectImpl(InternetRadioStation station) {
		titleView.setText(station.getTitle());
		TextView subtitle = findViewById(R.id.item_subtitle);
		String address = station.getHomePageUrl();
		if (android.text.TextUtils.isEmpty(address)) address = station.getStreamUrl();
		// Never expose credentials or stream tokens in the station list.
		subtitle.setText(address == null ? null : android.net.Uri.parse(address).getHost());
		subtitle.setVisibility(subtitle.length() == 0 ? GONE : VISIBLE);

		if (imageLoader == null) {
			setLibraryIcon(R.drawable.ic_menu_radio);
		} else {
			imageTask = imageLoader.loadImage(coverArtView, station, false, true);
		}
	}

	public void onUpdateImageView() {
		if(imageLoader != null) {
			imageTask = imageLoader.loadImage(coverArtView, item, false, true);
		}
	}
}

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
	Copyright 2014 (C) Scott Jackson
*/
package github.paroj.dsub2000.fragments;

import java.util.Collections;
import java.util.LinkedList;
import java.util.List;




import android.animation.ValueAnimator;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.Bundle;


import androidx.core.graphics.ColorUtils;
import androidx.core.view.MenuItemCompat;
import androidx.mediarouter.app.MediaRouteButton;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.ItemTouchHelper;
import android.util.Log;
import android.view.Display;
import android.view.GestureDetector;
import android.view.GestureDetector.OnGestureListener;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.EditText;
import android.widget.ImageButton;
import com.google.android.material.slider.Slider;
import android.widget.TextView;
import android.widget.ViewFlipper;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.adapter.SectionAdapter;
import github.paroj.dsub2000.audiofx.EqualizerController;
import github.paroj.dsub2000.domain.Bookmark;
import github.paroj.dsub2000.domain.PlayerState;
import github.paroj.dsub2000.domain.RepeatMode;
import github.paroj.dsub2000.domain.ServerInfo;
import github.paroj.dsub2000.service.DownloadFile;
import github.paroj.dsub2000.service.DownloadService;
import github.paroj.dsub2000.service.DownloadService.OnSongChangedListener;
import github.paroj.dsub2000.service.MusicService;
import github.paroj.dsub2000.service.MusicServiceFactory;
import github.paroj.dsub2000.service.OfflineException;
import github.paroj.dsub2000.service.ServerTooOldException;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.SilentBackgroundTask;
import github.paroj.dsub2000.adapter.DownloadFileAdapter;

import github.paroj.dsub2000.view.FastScroller;
import github.paroj.dsub2000.view.RecyclingImageView;
import github.paroj.dsub2000.view.UpdateView;
import github.paroj.dsub2000.util.Sliders;
import github.paroj.dsub2000.util.Util;

import static github.paroj.dsub2000.domain.MusicDirectory.Entry;
import github.paroj.dsub2000.util.*;
import github.paroj.dsub2000.view.AutoRepeatButton;
import java.util.ArrayList;

import java.util.function.Consumer;

public class NowPlayingFragment extends SubsonicFragment implements OnGestureListener, SectionAdapter.OnItemClickedListener<DownloadFile>, OnSongChangedListener {
	private static final String TAG = NowPlayingFragment.class.getSimpleName();
	private static final int PERCENTAGE_OF_SCREEN_FOR_SWIPE = 10;

	private static final int ACTION_PREVIOUS = 1;
	private static final int ACTION_NEXT = 2;
	private static final int ACTION_REWIND = 3;
	private static final int ACTION_CLOSE = 4;

	private View artworkActions;
	private boolean tapForQueue;
	private int lastAlbumArtColor;
	private GradientDrawable glowDrawable;
	private ViewFlipper playlistFlipper;
	private View playbackContent;
	private TextView songTitleTextView;
	private TextView artistTextView;
	private RecyclingImageView albumArtImageView;
	private RecyclerView playlistView;
	private TextView positionTextView;
	private TextView durationTextView;
	private TextView statusTextView;
	private Slider progressBar;
	private AutoRepeatButton previousButton;
	private AutoRepeatButton nextButton;
	private AutoRepeatButton rewindButton;
	private AutoRepeatButton fastforwardButton;
	private View pauseButton;
	private View stopButton;
	private View startButton;
	private ImageButton repeatButton;
	private ImageButton toggleListButton;
	private ImageButton starButton;
	private ImageButton addToPlaylist;
	private ImageButton bookmarkButton;
	private ImageButton rateBadButton;
	private ImageButton rateGoodButton;
	private ImageButton rateCombinedButton;
	private ImageButton playbackSpeedButton;

	private DownloadFile currentPlaying;
	private int swipeDistance;
	private int swipeVelocity;

	private List<DownloadFile> songList;
	private DownloadFileAdapter songListAdapter;
	private boolean seekInProgress = false;
	private boolean startFlipped = false;
	private boolean scrollWhenLoaded = false;

	private int currentPlayingSize = 0;
	private MenuItem timerMenu;

	/**
	 * Called when the activity is first created.
	 */
	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		if(savedInstanceState != null) {
			if(savedInstanceState.getInt(Constants.FRAGMENT_DOWNLOAD_FLIPPER) == 1) {
				startFlipped = true;
			}
		}
		primaryFragment = false;
	}

	@Override
	public void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(Constants.FRAGMENT_DOWNLOAD_FLIPPER, playlistFlipper.getDisplayedChild());
	}

	@Override
	public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle bundle) {
		rootView = inflater.inflate(R.layout.now_playing, container, false);
		playbackContent = rootView.findViewById(R.id.playback_content);
		setTitle(R.string.button_bar_now_playing);

		WindowManager w = context.getWindowManager();
		Display d = w.getDefaultDisplay();
		swipeDistance = (d.getWidth() + d.getHeight()) * PERCENTAGE_OF_SCREEN_FOR_SWIPE / 100;
		swipeVelocity = (d.getWidth() + d.getHeight()) * PERCENTAGE_OF_SCREEN_FOR_SWIPE / 100;
		gestureScanner = new GestureDetector(this);
		View.OnTouchListener touchListener = (view, event) -> gestureScanner.onTouchEvent(event);
		View downloadLayout = rootView.findViewById(R.id.download_album_art_background);
		downloadLayout.setOnTouchListener(touchListener);
		artworkActions = rootView.findViewById(R.id.player_actions);
		albumArtImageView = rootView.findViewById(R.id.download_album_art_image);
		if (albumArtImageView != null && downloadLayout != null) {
			glowDrawable = new GradientDrawable();
			downloadLayout.setBackground(glowDrawable);
			albumArtImageView.setOnImageChangedListener(drawable -> {
				if (drawable == null || drawable instanceof TransitionDrawable) {
					return;
				}
				Bitmap bitmap = ImageUtil.getBitmapFromDrawable(drawable);
				int albumArtColor = ImageUtil.getVibrantColorFromBitmap(bitmap, Color.TRANSPARENT);
				if (albumArtColor == Color.TRANSPARENT || lastAlbumArtColor == albumArtColor) {
					return;
				}

				int gWidth = downloadLayout.getMeasuredWidth();
				int gHeight = downloadLayout.getMeasuredHeight();
				float gradientRadius = Math.max(gWidth, gHeight) * 0.52f;
				glowDrawable.setGradientType(GradientDrawable.RADIAL_GRADIENT);
				glowDrawable.setGradientRadius(gradientRadius);
				glowDrawable.setDither(true);

				ValueAnimator animator = ValueAnimator.ofArgb(lastAlbumArtColor, albumArtColor);
				animator.setDuration(900);
				animator.addUpdateListener(animation -> {
					int color = (int) animation.getAnimatedValue();
					glowDrawable.setColors(new int[]{
							ColorUtils.setAlphaComponent(color, 100),
							ColorUtils.setAlphaComponent(color, 100),
							ColorUtils.setAlphaComponent(color, 100),
							ColorUtils.setAlphaComponent(color, 80),
							ColorUtils.setAlphaComponent(color, 0)
					});
				});
				animator.start();
				lastAlbumArtColor = albumArtColor;
			});
			albumArtImageView.setClipToOutline(true);
			albumArtImageView.setOnTouchListener(touchListener);
		}

		playlistFlipper = (ViewFlipper)rootView.findViewById(R.id.download_playlist_flipper);
		artistTextView = rootView.findViewById(R.id.download_artist);
		rootView.findViewById(R.id.queue_locate).setOnClickListener(v -> scrollToCurrent());
		songTitleTextView = rootView.findViewById(R.id.download_song_title);
		positionTextView = rootView.findViewById(R.id.download_position);
		durationTextView = rootView.findViewById(R.id.download_duration);
		statusTextView = rootView.findViewById(R.id.download_status);
		progressBar = rootView.findViewById(R.id.download_progress_bar);
		previousButton = rootView.findViewById(R.id.download_previous);
		nextButton = rootView.findViewById(R.id.download_next);
		rewindButton = rootView.findViewById(R.id.download_rewind);
		fastforwardButton = rootView.findViewById(R.id.download_fastforward);
		pauseButton = rootView.findViewById(R.id.download_pause);
		stopButton = rootView.findViewById(R.id.download_stop);
		startButton = rootView.findViewById(R.id.download_start);
		repeatButton = rootView.findViewById(R.id.download_repeat);
		bookmarkButton = rootView.findViewById(R.id.download_bookmark);
		rateBadButton = rootView.findViewById(R.id.download_rating_bad);
		rateGoodButton = rootView.findViewById(R.id.download_rating_good);
		rateCombinedButton = rootView.findViewById(R.id.download_rating_combined);
		playbackSpeedButton = rootView.findViewById(R.id.download_playback_speed);
		toggleListButton = rootView.findViewById(R.id.download_toggle_list);

		playlistView = rootView.findViewById(R.id.download_list);
		FastScroller fastScroller = rootView.findViewById(R.id.download_fast_scroller);
		fastScroller.attachRecyclerView(playlistView);
		setupLayoutManager(playlistView, false);
		ItemTouchHelper touchHelper = new ItemTouchHelper(new DownloadFileItemHelperCallback(this, true));
		touchHelper.attachToRecyclerView(playlistView);

		starButton = rootView.findViewById(R.id.download_star);
		addToPlaylist = rootView.findViewById(R.id.download_add_to_playlist);
		bindArtworkAction(starButton, DownloadService::toggleStarred);
		bindArtworkAction(rateBadButton, service -> service.toggleRating(1));
		bindArtworkAction(rateGoodButton, service -> service.toggleRating(5));
		bindArtworkAction(rateCombinedButton, service -> service.selectRating(context));
		bindArtworkAction(bookmarkButton, this::createBookmark);
		bindArtworkAction(playbackSpeedButton, this::showPlaybackSpeed);
		bindArtworkAction(addToPlaylist, service -> {
			if (currentPlaying != null) addToPlaylist(Collections.singletonList(currentPlaying.getSong()));
		});

		pauseButton.setOnTouchListener(touchListener);
		stopButton.setOnTouchListener(touchListener);
		startButton.setOnTouchListener(touchListener);
		bookmarkButton.setOnTouchListener(touchListener);
		rateBadButton.setOnTouchListener(touchListener);
		rateGoodButton.setOnTouchListener(touchListener);
		rateCombinedButton.setOnTouchListener(touchListener);
		playbackSpeedButton.setOnTouchListener(touchListener);

		previousButton.setOnClickListener(view -> {
			warnIfStorageUnavailable();
			sendCommand(DownloadService::previous);
		});
		previousButton.setOnRepeatListener(() -> changeProgress(true));

		nextButton.setOnClickListener(view -> {
			warnIfStorageUnavailable();
			sendCommand(DownloadService::next);
		});
		nextButton.setOnRepeatListener(() -> changeProgress(false));

		rewindButton.setOnClickListener(view -> changeProgress(true));
		rewindButton.setOnRepeatListener(() -> changeProgress(true));
		fastforwardButton.setOnClickListener(view -> changeProgress(false));
		fastforwardButton.setOnRepeatListener(() -> changeProgress(false));

		pauseButton.setOnClickListener(view -> sendCommand(DownloadService::pause));
		stopButton.setOnClickListener(view -> sendCommand(DownloadService::stop));
		startButton.setOnClickListener(view -> {
			warnIfStorageUnavailable();
			sendCommand(DownloadService::start);
		});

		repeatButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				RepeatMode repeatMode = getDownloadService().getRepeatMode().next();
				getDownloadService().setRepeatMode(repeatMode);
				switch (repeatMode) {
					case OFF:
						Util.toast(context, R.string.download_repeat_off);
						break;
					case ALL:
						Util.toast(context, R.string.download_repeat_all);
						break;
					case SINGLE:
						Util.toast(context, R.string.download_repeat_single);
						break;
					default:
						break;
				}
				updateRepeatButton();
			}
		});

		toggleListButton.setOnClickListener(v -> toggleFullscreenAlbumArt());
		tapForQueue = Util.getPreferences(context).getBoolean(Constants.PREFERENCES_KEY_TAP_COVER_FOR_PLAYLIST, false);
		albumArtImageView.setContentDescription(getString(tapForQueue ? R.string.player_show_queue : R.string.more_actions));
		albumArtImageView.setOnClickListener(v -> {
			if (tapForQueue && toggleListButton.isShown()) toggleFullscreenAlbumArt();
			else showArtworkActions();
		});

		progressBar.setLabelFormatter(value -> Util.formatDuration(Math.round(value) / 1000));
		progressBar.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
			@Override
			public void onStopTrackingTouch(final Slider slider) {
				int seekTo = Sliders.getProgress(slider);
				seekInProgress = false;
				sendCommand(service -> service.seekTo(seekTo));
			}

			@Override
			public void onStartTrackingTouch(final Slider slider) {
				seekInProgress = true;
			}
		});
		progressBar.addOnChangeListener((slider, value, fromUser) -> {
			if (fromUser) {
				positionTextView.setText(Util.formatDuration(Math.round(value) / 1000));
			}
		});

		return rootView;
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater menuInflater) {
		DownloadService downloadService = getDownloadService();
		if(Util.isOffline(context)) {
			menuInflater.inflate(R.menu.nowplaying_offline, menu);
		} else {
			menuInflater.inflate(R.menu.nowplaying, menu);
		}
		if(downloadService != null && downloadService.getSleepTimer()) {
			int timeRemaining = downloadService.getSleepTimeRemaining();
			timerMenu = menu.findItem(R.id.menu_toggle_timer);
			if(timeRemaining > 1){
				timerMenu.setTitle(context.getResources().getString(R.string.download_stop_time_remaining, Util.formatDuration(timeRemaining)));
			} else {
				timerMenu.setTitle(R.string.menu_set_timer);
			}
		}
		if(downloadService != null && downloadService.getKeepScreenOn()) {
			menu.findItem(R.id.menu_screen_on_off).setChecked(true);
		}
		if(downloadService != null && downloadService.isRemovePlayed()) {
			menu.findItem(R.id.menu_remove_played).setChecked(true);
		}

		boolean equalizerAvailable = downloadService != null && downloadService.getEqualizerAvailable();
		boolean isRemoteEnabled = downloadService != null && downloadService.isRemoteEnabled();
		if(equalizerAvailable && !isRemoteEnabled) {
			SharedPreferences prefs = Util.getPreferences(context);
			boolean equalizerOn = prefs.getBoolean(Constants.PREFERENCES_EQUALIZER_ON, false);
			if (equalizerOn && downloadService != null) {
				if(downloadService.getEqualizerController() != null && downloadService.getEqualizerController().isEnabled()) {
					menu.findItem(R.id.menu_equalizer).setChecked(true);
				}
			}
		} else {
			menu.removeItem(R.id.menu_equalizer);
		}

		playbackSpeedButton.setVisibility(isRemoteEnabled ? View.GONE : View.VISIBLE);

		if(downloadService != null) {
			MenuItem mediaRouteItem = menu.findItem(R.id.menu_mediaroute);
			if(mediaRouteItem != null) {
				MediaRouteButton mediaRouteButton = (MediaRouteButton) MenuItemCompat.getActionView(mediaRouteItem);
				mediaRouteButton.setRouteSelector(downloadService.getRemoteSelector());
				// DLNA discovery is expensive, so its provider is only registered
				// when the cast dialog is actually about to be opened.
				mediaRouteButton.setOnClickListener(new View.OnClickListener() {
					@Override
					public void onClick(View view) {
						downloadService.ensureRemoteRoutes();
					}
				});
			}

			if(downloadService.isCurrentPlayingSingle()) {
				if(!Util.isOffline(context)) {
					menu.removeItem(R.id.menu_save_playlist);
				}

				menu.removeItem(R.id.menu_batch_mode);
				menu.removeItem(R.id.menu_remove_played);
			}
		}

		if (downloadService == null || downloadService.getSongs().isEmpty()) {
			menu.removeItem(R.id.menu_remove_all);
			menu.removeItem(R.id.menu_save_playlist);
			menu.removeItem(R.id.menu_batch_mode);
			menu.removeItem(R.id.menu_shuffle);
			menu.removeItem(R.id.menu_remove_played);
		} else if (menu.findItem(R.id.menu_batch_mode) != null) {
			menu.findItem(R.id.menu_batch_mode).setChecked(
					Util.getPreferences(context).getBoolean(Constants.PREFERENCES_KEY_BATCH_MODE, false));
		}
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem menuItem) {
		if(menuItemSelected(menuItem.getItemId(), null)) {
			return true;
		}

		return super.onOptionsItemSelected(menuItem);
	}

	@Override
	public void onCreateContextMenu(Menu menu, MenuInflater menuInflater, UpdateView<DownloadFile> updateView, DownloadFile downloadFile) {
		if(Util.isOffline(context)) {
			menuInflater.inflate(R.menu.nowplaying_context_offline, menu);
		} else {
			menuInflater.inflate(R.menu.nowplaying_context, menu);
			menu.findItem(R.id.song_menu_star).setTitle(downloadFile.getSong().isStarred() ? R.string.common_unstar : R.string.common_star);
		}

		if (downloadFile.getSong().getParent() == null) {
			menu.findItem(R.id.menu_show_album).setVisible(false);
			menu.findItem(R.id.menu_show_artist).setVisible(false);
		}

		MenuUtil.hideMenuItems(context, menu, updateView);
	}

	@Override
	public boolean onContextItemSelected(MenuItem menuItem, UpdateView<DownloadFile> updateView, DownloadFile downloadFile) {
		if(onContextItemSelected(menuItem, downloadFile.getSong())) {
			return true;
		}

		return menuItemSelected(menuItem.getItemId(), downloadFile);
	}

	private boolean menuItemSelected(int menuItemId, final DownloadFile song) {
		List<Entry> songs;
		switch (menuItemId) {
			case R.id.menu_show_album: case R.id.menu_show_artist:
				Entry entry = song.getSong();

				Intent intent = new Intent(context, SubsonicFragmentActivity.class);
				intent.putExtra(Constants.INTENT_EXTRA_VIEW_ALBUM, true);
				String albumId;
				String albumName;
				if(menuItemId == R.id.menu_show_album) {
					if(Util.isTagBrowsing(context)) {
						albumId = entry.getAlbumId();
					} else {
						albumId = entry.getParent();
					}
					albumName = entry.getAlbum();
				} else {
					if(Util.isTagBrowsing(context)) {
						albumId = entry.getArtistId();
					} else {
						albumId = entry.getGrandParent();
						if(albumId == null) {
							intent.putExtra(Constants.INTENT_EXTRA_NAME_CHILD_ID, entry.getParent());
						}
					}
					albumName = entry.getArtist();
					intent.putExtra(Constants.INTENT_EXTRA_NAME_ARTIST, true);
				}
				intent.putExtra(Constants.INTENT_EXTRA_NAME_ID, albumId);
				intent.putExtra(Constants.INTENT_EXTRA_NAME_NAME, albumName);
				intent.putExtra(Constants.INTENT_EXTRA_FRAGMENT_TYPE, "Artist");

				if(Util.isOffline(context)) {
					try {
						// This should only be successful if this is a online song in offline mode
						Integer.parseInt(entry.getParent());
						String root = FileUtil.getMusicDirectory(context).getPath();
						String id = root + "/" + entry.getPath();
						id = id.substring(0, id.lastIndexOf("/"));
						if(menuItemId == R.id.menu_show_album) {
							intent.putExtra(Constants.INTENT_EXTRA_NAME_ID, id);
						}
						id = id.substring(0, id.lastIndexOf("/"));
						if(menuItemId != R.id.menu_show_album) {
							intent.putExtra(Constants.INTENT_EXTRA_NAME_ID, id);
							intent.putExtra(Constants.INTENT_EXTRA_NAME_NAME, entry.getArtist());
							intent.removeExtra(Constants.INTENT_EXTRA_NAME_CHILD_ID);
						}
					} catch(Exception e) {
						// Do nothing, entry.getParent() is fine
					}
				}

				intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
				Util.startActivityWithoutTransition(context, intent);
				return true;
			case R.id.menu_remove_all:
				Util.confirmDialog(context, R.string.download_menu_remove_all, "", new DialogInterface.OnClickListener() {
					@Override
					public void onClick(DialogInterface dialog, int which) {
						new SilentBackgroundTask<Void>(context) {
							@Override
							protected Void doInBackground() throws Throwable {
								getDownloadService().setShufflePlayEnabled(false);
								getDownloadService().clear();
								return null;
							}

							@Override
							protected void done(Void result) {
								context.closeNowPlaying();
							}
						}.execute();
					}
				});
				return true;
			case R.id.menu_screen_on_off:
				if (getDownloadService().getKeepScreenOn()) {
					context.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
					getDownloadService().setKeepScreenOn(false);
				} else {
					context.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
					getDownloadService().setKeepScreenOn(true);
				}
				context.supportInvalidateOptionsMenu();
				return true;
			case R.id.menu_remove_played:
				if (getDownloadService().isRemovePlayed()) {
					getDownloadService().setRemovePlayed(false);
				} else {
					getDownloadService().setRemovePlayed(true);
				}
				context.supportInvalidateOptionsMenu();
				return true;
			case R.id.menu_shuffle:
				new SilentBackgroundTask<Void>(context) {
					@Override
					protected Void doInBackground() throws Throwable {
						getDownloadService().shuffle();
						return null;
					}

					@Override
					protected void done(Void result) {
						Util.toast(context, R.string.download_menu_shuffle_notification);
					}
				}.execute();
				return true;
			case R.id.menu_save_playlist:
				List<Entry> entries = new LinkedList<Entry>();
				for (DownloadFile downloadFile : getDownloadService().getSongs()) {
					entries.add(downloadFile.getSong());
				}
				createNewPlaylist(entries, true);
				return true;
			case R.id.menu_rate:
				UpdateHelper.setRating(context, song.getSong());
				return true;
			case R.id.menu_toggle_timer:
				if(getDownloadService().getSleepTimer()) {
					getDownloadService().stopSleepTimer();
					context.supportInvalidateOptionsMenu();
				} else {
					startTimer();
				}
				return true;
			case R.id.menu_info:
				displaySongInfo(song.getSong());
				return true;
			case R.id.menu_share:
				songs = new ArrayList<Entry>(1);
				songs.add(song.getSong());
				createShare(songs);
				return true;
			case R.id.menu_equalizer: {
				DownloadService downloadService = getDownloadService();
				if (downloadService != null) {
					EqualizerController controller = downloadService.getEqualizerController();
					if(controller != null) {
						SubsonicFragment fragment = new EqualizerFragment();
						replaceFragment(fragment);


						return true;
					}
				}

				// Any failed condition will get here
				Util.toast(context, "Failed to start equalizer.  Try restarting.");
				return true;
			}case R.id.menu_batch_mode:
				if(Util.isBatchMode(context)) {
					Util.setBatchMode(context, false);
					songListAdapter.notifyDataSetChanged();
				} else {
					Util.setBatchMode(context, true);
					songListAdapter.notifyDataSetChanged();
				}
				context.supportInvalidateOptionsMenu();

				return true;
			default:
				return false;
		}
	}

	@Override
	public void onStart() {
		super.onStart();
		if(this.primaryFragment) {
			onResumeHandlers();
		} else {
			update();
		}
	}
	private void onResumeHandlers() {
		final DownloadService downloadService = getDownloadService();
		if (downloadService == null || downloadService.getCurrentPlaying() == null || startFlipped) {
			showQueueView(1);
			startFlipped = false;
		}
		if (downloadService != null && downloadService.getKeepScreenOn()) {
			context.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		} else {
			context.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		}

		updateButtons();

		if(currentPlaying == null && downloadService != null && currentPlaying == downloadService.getCurrentPlaying()) {
			getImageLoader().loadImage(albumArtImageView, (Entry) null, true, false);
		}

		context.runWhenServiceAvailable(new Runnable() {
			@Override
			public void run() {
				if (primaryFragment) {
					DownloadService downloadService = getDownloadService();
					downloadService.addOnSongChangedListener(NowPlayingFragment.this, true);
				}
				updateRepeatButton();
				updateTitle();
			}
		});
	}

	@Override
	public void onStop() {
		super.onStop();
		onPauseHandlers();
	}
	private void onPauseHandlers() {
		DownloadService downloadService = getDownloadService();
		if (downloadService != null) downloadService.removeOnSongChangeListener(this);
		if (playlistFlipper != null) showQueueView(0);
	}

	@Override
	public void setPrimaryFragment(boolean primary) {
		super.setPrimaryFragment(primary);
		if(rootView != null) {
			if(primary) {
				onResumeHandlers();
			} else {
				onPauseHandlers();
			}
		}
	}

	@Override
	public void setTitle(int title) {
		this.title = context.getResources().getString(title);
		if(this.primaryFragment) {
			context.setTitle(this.title);
		}
	}
	@Override
	public void setSubtitle(CharSequence title) {
		this.subtitle = title;
		if(this.primaryFragment) {
			context.setSubtitle(title);
		}
	}

	@Override
	public SectionAdapter getCurrentAdapter() {
		return songListAdapter;
	}

	private void updateButtons() {
		SharedPreferences prefs = Util.getPreferences(context);
		boolean online = !Util.isOffline(context);
		boolean combined = prefs.getBoolean(Constants.PREFERENCES_KEY_COMBINE_THUMBS_UP_DOWN, false);
		starButton.setVisibility(prefs.getBoolean(Constants.PREFERENCES_KEY_MENU_STAR, true) ? View.VISIBLE : View.GONE);
		bookmarkButton.setVisibility(online && ServerInfo.canBookmark(context) ? View.VISIBLE : View.GONE);
		addToPlaylist.setVisibility(online ? View.VISIBLE : View.GONE);
		rateCombinedButton.setVisibility(online && combined ? View.VISIBLE : View.GONE);
		rateBadButton.setVisibility(online && !combined ? View.VISIBLE : View.GONE);
		rateGoodButton.setVisibility(rateBadButton.getVisibility());
	}

	// Scroll to current playing/downloading.
	private void scrollToCurrent() {
		if (getDownloadService() == null || songListAdapter == null) {
			scrollWhenLoaded = true;
			return;
		}

		// Try to get position of current playing/downloading
		int position = songListAdapter.getItemPosition(currentPlaying);
		if(position == -1) {
			DownloadFile currentDownloading = getDownloadService().getCurrentDownloading();
			position = songListAdapter.getItemPosition(currentDownloading);
		}

		// If found, scroll to it
		if(position != -1) {
			LinearLayoutManager layoutManager = (LinearLayoutManager) playlistView.getLayoutManager();
			layoutManager.scrollToPositionWithOffset(Math.max(0, position - 1), 0);
		}
	}

	private void update() {
		if(startFlipped) {
			startFlipped = false;
			scrollToCurrent();
		}
	}

	protected void startTimer() {
		View dialogView = context.getLayoutInflater().inflate(R.layout.start_timer, null);

		// Setup length label
		final TextView lengthBox = (TextView) dialogView.findViewById(R.id.timer_length_label);
		final SharedPreferences prefs = Util.getPreferences(context);
		String lengthString = prefs.getString(Constants.PREFERENCES_KEY_SLEEP_TIMER_DURATION, "5");
		int length = Integer.parseInt(lengthString);
		Slider lengthBar = dialogView.findViewById(R.id.timer_length_bar);
		// The slider uses progressively larger increments for long timers.
		int position = timerPosition(length, (int) lengthBar.getValueTo());
		lengthBar.setValue(position);
		lengthBox.setText(formatTimer(position));
		lengthBar.setLabelFormatter(value -> formatTimer(Math.round(value)));
		lengthBar.addOnChangeListener((slider, value, fromUser) ->
				lengthBox.setText(formatTimer(Math.round(value))));

		AlertDialog.Builder builder = new MaterialAlertDialogBuilder(context);
		builder.setTitle(R.string.menu_set_timer)
				.setView(dialogView)
				.setPositiveButton(R.string.common_ok, new DialogInterface.OnClickListener() {
					@Override
					public void onClick(DialogInterface dialog, int id) {
						int length = getMinutes(Sliders.getProgress(lengthBar));

						SharedPreferences.Editor editor = prefs.edit();
						editor.putString(Constants.PREFERENCES_KEY_SLEEP_TIMER_DURATION, Integer.toString(length));
						editor.commit();

						getDownloadService().setSleepTimerDuration(length);
						getDownloadService().startSleepTimer();
						context.supportInvalidateOptionsMenu();
					}
				})
				.setNegativeButton(R.string.common_cancel, null);
		AlertDialog dialog = builder.create();
		dialog.show();
	}

	private String formatTimer(int position) {
		int minutes = getMinutes(position);
		return android.text.format.DateUtils.formatElapsedTime(minutes * 60L);
	}

	static int timerPosition(int minutes, int lastPosition) {
		int position = 1;
		while (position < lastPosition && getMinutes(position) < minutes) position++;
		return position;
	}

	static int getMinutes(int position) {
		if (position <= 30) return position;
		if (position <= 48) return 30 + (position - 30) * 5;
		if (position <= 56) return 120 + (position - 48) * 30;
		if (position <= 80) return 360 + (position - 56) * 60;
		return 1800 + (position - 80) * 150;
	}

	private void bindArtworkAction(View button, Consumer<DownloadService> action) {
		button.setOnClickListener(v -> {
			DownloadService service = getDownloadService();
			if (service == null) return;
			showArtworkActions();
			action.accept(service);
		});
	}

	private void showArtworkActions() {
		View actions = artworkActions;
		actions.animate().cancel();
		actions.setVisibility(currentPlaying == null ? View.GONE : View.VISIBLE);
		actions.setAlpha(1f);
		// Keep actions reachable when tapping the cover has another meaning.
		if (currentPlaying == null || tapForQueue ||
				context.getSystemService(AccessibilityManager.class).isTouchExplorationEnabled()) return;
		actions.animate().alpha(0f).setStartDelay(3000).setDuration(250)
				.withEndAction(() -> actions.setVisibility(View.INVISIBLE));
	}

	private void showQueueView(int child) {
		playlistFlipper.setDisplayedChild(child);
		toggleListButton.setImageResource(child == 1 ? R.drawable.ic_action_album :
				DrawableTint.getDrawableRes(context, R.attr.toggle_list));
		toggleListButton.setSelected(child == 1);
		toggleListButton.setContentDescription(getString(child == 1 ? R.string.player_show_art : R.string.player_show_queue));
	}

	private void toggleFullscreenAlbumArt() {
		if (songListAdapter != null) songListAdapter.stopActionMode();
		boolean openQueue = playlistFlipper.getDisplayedChild() == 0;
		if (openQueue) scrollToCurrent();
		playlistFlipper.setInAnimation(context, android.R.anim.fade_in);
		playlistFlipper.setOutAnimation(context, android.R.anim.fade_out);
		showQueueView(openQueue ? 1 : 0);
		if (openQueue) UpdateView.triggerUpdate();
		else showArtworkActions();
	}

	private void sendCommand(Consumer<DownloadService> command) {
		DownloadService service = getDownloadService();
		if (service != null) service.postPlaybackCommand(command);
	}

	private void changeProgress(boolean rewind) {
		sendCommand(rewind ? DownloadService::rewind : DownloadService::fastForward);
	}

	private void createBookmark(DownloadService downloadService) {
		final DownloadFile currentDownload = downloadService.getCurrentPlaying();
		if(currentDownload == null) {
			return;
		}

		View dialogView = context.getLayoutInflater().inflate(R.layout.create_bookmark, null);
		final EditText commentBox = (EditText)dialogView.findViewById(R.id.comment_text);

		AlertDialog.Builder builder = new MaterialAlertDialogBuilder(context);
		builder.setTitle(R.string.download_save_bookmark_title)
				.setView(dialogView)
				.setPositiveButton(R.string.common_ok, new DialogInterface.OnClickListener() {
					@Override
					public void onClick(DialogInterface dialog, int id) {
						String comment = commentBox.getText().toString();

						createBookmark(currentDownload, comment);
					}
				})
				.setNegativeButton(R.string.common_cancel, null);
		AlertDialog dialog = builder.create();
		dialog.show();
	}
	private void createBookmark(final DownloadFile currentDownload, final String comment) {
		DownloadService downloadService = getDownloadService();
		if(downloadService == null) {
			return;
		}

		final Entry currentSong = currentDownload.getSong();
		final int position = downloadService.getPlayerPosition();
		final Bookmark oldBookmark = currentSong.getBookmark();
		currentSong.setBookmark(new Bookmark(position));
		setBookmarked(true);

		new SilentBackgroundTask<Void>(context) {
			@Override
			protected Void doInBackground() throws Throwable {
				MusicService musicService = MusicServiceFactory.getMusicService(context);
				musicService.createBookmark(currentSong, position, comment, context, null);

				new UpdateHelper.EntryInstanceUpdater(currentSong) {
					@Override
					public void update(Entry found) {
						found.setBookmark(new Bookmark(position));
					}
				}.execute();

				return null;
			}

			@Override
			protected void done(Void result) {
				Util.toast(context, R.string.download_save_bookmark);
			}

			@Override
			protected void error(Throwable error) {
				Log.w(TAG, "Failed to create bookmark", error);
				currentSong.setBookmark(oldBookmark);

				if (currentPlaying == currentDownload) setBookmarked(oldBookmark != null);

				String msg;
				if(error instanceof OfflineException || error instanceof ServerTooOldException) {
					msg = getErrorMessage(error);
				} else {
					msg = context.getResources().getString(R.string.download_save_bookmark_failed) + getErrorMessage(error);
				}

				Util.toast(context, msg, false);
			}
		}.execute();
	}

	@Override
	public boolean onDown(MotionEvent me) {

		return false;
	}

	@Override
	public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
		final DownloadService downloadService = getDownloadService();
		if (downloadService == null || e1 == null || e2 == null) {
			return false;
		}

		// Right to Left swipe
		int action = 0;
		if (e1.getX() - e2.getX() > swipeDistance && Math.abs(velocityX) > swipeVelocity) {
			action = ACTION_NEXT;
		}
		// Left to Right swipe
		else if (e2.getX() - e1.getX() > swipeDistance && Math.abs(velocityX) > swipeVelocity) {
			action = ACTION_PREVIOUS;
		}
		// Top to Bottom swipe
		else if (e2.getY() - e1.getY() > swipeDistance && Math.abs(velocityY) > swipeVelocity) {
			action = ACTION_CLOSE;
		}
		// Bottom to Top swipe
		else if (e1.getY() - e2.getY() > swipeDistance && Math.abs(velocityY) > swipeVelocity) {
			action = ACTION_REWIND;
		}

		Rect rect = new Rect();
		albumArtImageView.getGlobalVisibleRect(rect);
		int x = (int) e1.getRawX();
		int y = (int) e1.getRawY();
		boolean startedOnImage = rect.contains(x, y);
		if (!startedOnImage && action != ACTION_CLOSE) {
			return false;
		}

		if (action == ACTION_CLOSE) {
			context.closeNowPlaying();
			return true;
		}
		if (action == 0) return false;
		warnIfStorageUnavailable();
		switch (action) {
			case ACTION_NEXT: sendCommand(DownloadService::next); break;
			case ACTION_PREVIOUS: sendCommand(DownloadService::previous); break;
			case ACTION_REWIND: sendCommand(DownloadService::rewind); break;
		}
		return true;
	}

	@Override
	public void onLongPress(MotionEvent e) {
	}

	@Override
	public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
		return false;
	}

	@Override
	public void onShowPress(MotionEvent e) {
	}

	@Override
	public boolean onSingleTapUp(MotionEvent e) {
		return false;
	}

	@Override
	public void onItemClicked(UpdateView<DownloadFile> updateView, final DownloadFile item) {
		warnIfStorageUnavailable();
		sendCommand(service -> service.play(item));
	}

	@Override
	public void onSongChanged(DownloadFile currentPlaying, int currentPlayingIndex, boolean shouldFastForward) {
		this.currentPlaying = currentPlaying;
		setupSubtitle(currentPlayingIndex);

		updateMediaButton(shouldFastForward);
		updateTitle();
	}

	private void updateMediaButton(boolean shouldFastForward) {
		DownloadService downloadService = getDownloadService();
		if(downloadService.isCurrentPlayingSingle()) {
			previousButton.setVisibility(View.GONE);
			nextButton.setVisibility(View.GONE);
			rewindButton.setVisibility(View.GONE);
			fastforwardButton.setVisibility(View.GONE);
		} else {
			if (downloadService.shouldFastForward()) {
				previousButton.setVisibility(View.GONE);
				nextButton.setVisibility(View.GONE);

				rewindButton.setVisibility(View.VISIBLE);
				fastforwardButton.setVisibility(View.VISIBLE);
			} else {
				previousButton.setVisibility(View.VISIBLE);
				nextButton.setVisibility(View.VISIBLE);

				rewindButton.setVisibility(View.GONE);
				fastforwardButton.setVisibility(View.GONE);
			}
		}
	}

	private void setupSubtitle(int currentPlayingIndex) {
		rootView.findViewById(R.id.queue_locate).setEnabled(currentPlaying != null);
		showArtworkActions();
		if (currentPlaying != null) {
			Entry song = currentPlaying.getSong();
			songTitleTextView.setText(song.getTitle());
			artistTextView.setText(song.getDisplayArtist());
			artistTextView.setVisibility(artistTextView.length() == 0 ? View.GONE : View.VISIBLE);
			statusTextView.setText(song.getAlbum());
			getImageLoader().loadImage(albumArtImageView, song, true, true);

			DownloadService downloadService = getDownloadService();
			if(downloadService.isCurrentPlayingSingle()) {
				setSubtitle(null);
			} else if(downloadService.isShufflePlayEnabled()) {
				setSubtitle(context.getResources().getString(R.string.download_playerstate_playing_shuffle));
			} else if(downloadService.isArtistRadio()) {
				setSubtitle(context.getResources().getString(R.string.download_playerstate_playing_artist_radio));
			} else {
				setSubtitle(context.getResources().getString(R.string.download_playing_out_of, currentPlayingIndex + 1, currentPlayingSize));
			}
		} else {
			songTitleTextView.setText(null);
			artistTextView.setText(null);
			statusTextView.setText(null);
			getImageLoader().loadImage(albumArtImageView, (Entry) null, true, false);
			setSubtitle(null);
		}
	}

	@Override
	public void onSongsChanged(List<DownloadFile> songs, DownloadFile currentPlaying, int currentPlayingIndex, boolean shouldFastForward) {
		DownloadService downloadService = getDownloadService();
		if (downloadService == null) return;
		boolean wasEmpty = currentPlayingSize == 0;
		currentPlayingSize = songs.size();
		boolean empty = songs.isEmpty() && currentPlaying == null;
		playbackContent.setVisibility(empty ? View.GONE : View.VISIBLE);
		if (empty && downloadService.isShufflePlayEnabled()) {
			setProgressVisible(true);
			updateProgress(getString(R.string.download_shuffle_loading));
		} else if (empty) {
			showEmpty(R.drawable.ic_action_song, R.string.queue_empty_title, R.string.browse_library,
					v -> context.browseLibrary());
		} else {
			setEmpty(false);
		}
		if (wasEmpty != songs.isEmpty()) context.invalidateOptionsMenu();

		if(songListAdapter == null) {
			songList = new ArrayList<>();
			songList.addAll(songs);
			playlistView.setAdapter(songListAdapter = new DownloadFileAdapter(context, songList, NowPlayingFragment.this));
		} else {
			songList.clear();
			songList.addAll(songs);
			songListAdapter.notifyDataSetChanged();
		}


		if(scrollWhenLoaded) {
			scrollToCurrent();
			scrollWhenLoaded = false;
		}

		if(this.currentPlaying != currentPlaying) {
			onSongChanged(currentPlaying, currentPlayingIndex, shouldFastForward);
			onMetadataUpdate(currentPlaying != null ? currentPlaying.getSong() : null, DownloadService.METADATA_UPDATED_ALL);
		} else {
			updateMediaButton(shouldFastForward);
			setupSubtitle(currentPlayingIndex);
		}

		if(downloadService.isCurrentPlayingSingle()) {
			toggleListButton.setVisibility(View.GONE);
			repeatButton.setVisibility(View.GONE);
		} else {
			toggleListButton.setVisibility(View.VISIBLE);
			repeatButton.setVisibility(View.VISIBLE);
		}
	}

	@Override
	public void onSongProgress(DownloadFile currentPlaying, int millisPlayed, Integer duration, boolean isSeekable) {
		if (currentPlaying != null) {
			int millisTotal = duration == null ? 0 : duration;

			positionTextView.setText(Util.formatDuration(millisPlayed / 1000));
			if(millisTotal > 0) {
				durationTextView.setText(Util.formatDuration(millisTotal / 1000));
			} else {
				durationTextView.setText("-:--");
			}
			Sliders.setMax(progressBar, millisTotal == 0 ? 100 : millisTotal); // Work-around for apparent bug.
			if(!seekInProgress) {
				Sliders.setProgress(progressBar, millisPlayed);
			}
			progressBar.setEnabled(isSeekable);
		} else {
			positionTextView.setText("0:00");
			durationTextView.setText("-:--");
			Sliders.setProgress(progressBar, 0);
			progressBar.setEnabled(false);
		}

		DownloadService downloadService = getDownloadService();
		if(downloadService != null && downloadService.getSleepTimer() && timerMenu != null) {
			int timeRemaining = downloadService.getSleepTimeRemaining();
			if(timeRemaining > 1){
				timerMenu.setTitle(context.getResources().getString(R.string.download_stop_time_remaining, Util.formatDuration(timeRemaining)));
			} else {
				timerMenu.setTitle(R.string.menu_set_timer);
			}
		}
	}

	@Override
	public void onStateUpdate(DownloadFile downloadFile, PlayerState playerState) {
		switch (playerState) {
			case DOWNLOADING:
				if(currentPlaying != null) {
					if(Util.isWifiRequiredForDownload(context) || Util.isLocalNetworkRequiredForDownload(context)) {
						statusTextView.setText(context.getResources().getString(R.string.download_playerstate_mobile_disabled));
					} else {
						long bytes = currentPlaying.getPartialFile().length();
						statusTextView.setText(context.getResources().getString(R.string.download_playerstate_downloading, Util.formatLocalizedBytes(bytes, context)));
					}
				}
				break;
			case PREPARING:
				statusTextView.setText(R.string.download_playerstate_buffering);
				break;
			default:
				statusTextView.setText(currentPlaying == null ? null : currentPlaying.getSong().getAlbum());
				break;
		}

		switch (playerState) {
			case STARTED:
				pauseButton.setVisibility(View.VISIBLE);
				stopButton.setVisibility(View.INVISIBLE);
				startButton.setVisibility(View.INVISIBLE);
				break;
			case DOWNLOADING:
			case PREPARING:
				pauseButton.setVisibility(View.INVISIBLE);
				stopButton.setVisibility(View.VISIBLE);
				startButton.setVisibility(View.INVISIBLE);
				break;
			default:
				pauseButton.setVisibility(View.INVISIBLE);
				stopButton.setVisibility(View.INVISIBLE);
				startButton.setVisibility(View.VISIBLE);
				break;
		}
	}

	@Override
	public void onMetadataUpdate(Entry song, int fieldChange) {
		boolean starred = song != null && song.isStarred();
		starButton.setSelected(starred);
		starButton.setContentDescription(getString(starred ? R.string.common_unstar : R.string.common_star));
		rateBadButton.setSelected(song != null && song.getRating() == 1);
		rateGoodButton.setSelected(song != null && song.getRating() == 5);
		rateBadButton.setImageResource(rateBadButton.isSelected() ?
				R.drawable.ic_action_rating_bad_selected : R.drawable.ic_action_rating_bad);
		rateGoodButton.setImageResource(rateGoodButton.isSelected() ?
				R.drawable.ic_action_rating_good_selected : R.drawable.ic_action_rating_good);
		setBookmarked(song != null && song.getBookmark() != null);

		if(song != null && albumArtImageView != null && fieldChange == DownloadService.METADATA_UPDATED_COVER_ART) {
			getImageLoader().loadImage(albumArtImageView, song, true, true);
		}
	}

	private void setBookmarked(boolean bookmarked) {
		bookmarkButton.setSelected(bookmarked);
		bookmarkButton.setImageResource(bookmarked ? R.drawable.ic_menu_bookmark_selected : R.drawable.ic_action_bookmark);
	}

	public void updateRepeatButton() {
		DownloadService downloadService = getDownloadService();
		repeatButton.setSelected(downloadService.getRepeatMode() != RepeatMode.OFF);
		switch (downloadService.getRepeatMode()) {
			case OFF:
				repeatButton.setContentDescription(getString(R.string.download_repeat_off));
				repeatButton.setImageResource(DrawableTint.getDrawableRes(context, R.attr.media_button_repeat_off));
				break;
			case ALL:
				repeatButton.setContentDescription(getString(R.string.download_repeat_all));
				repeatButton.setImageResource(DrawableTint.getDrawableRes(context, R.attr.media_button_repeat_all));
				break;
			case SINGLE:
				repeatButton.setContentDescription(getString(R.string.download_repeat_single));
				repeatButton.setImageResource(DrawableTint.getDrawableRes(context, R.attr.media_button_repeat_single));
				break;
			default:
				break;
		}
	}
	private void updateTitle() {
		DownloadService downloadService = getDownloadService();
		float playbackSpeed = downloadService.getPlaybackSpeed();

		String title = context.getResources().getString(R.string.button_bar_now_playing);
		int stringRes = -1;
		if(playbackSpeed == 0.5f) {
			stringRes = R.string.download_playback_speed_half;
		} else if(playbackSpeed == 1.5f) {
			stringRes = R.string.download_playback_speed_one_half;
		} else if(playbackSpeed == 2.0f) {
			stringRes = R.string.download_playback_speed_double;
		} else if(playbackSpeed == 3.0f) {
			stringRes = R.string.download_playback_speed_tripple;
		}

		String playbackSpeedText = null;
		if(stringRes != -1) {
			playbackSpeedText = context.getResources().getString(stringRes);
		} else if(Math.abs(playbackSpeed - 1.0) > 0.01) {
			playbackSpeedText = Float.toString(playbackSpeed) + "x";
		}

		if(playbackSpeedText != null) {
			title += " (" + playbackSpeedText + ")";
		}
		setTitle(title);
	}

	@Override
	protected List<Entry> getSelectedEntries() {
		List<DownloadFile> selected = getCurrentAdapter().getSelected();
		List<Entry> entries = new ArrayList<>();

		for(DownloadFile downloadFile: selected) {
			if(downloadFile.getSong() != null) {
				entries.add(downloadFile.getSong());
			}
		}

		return entries;
	}

	private void showPlaybackSpeed(DownloadService service) {
		MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
		View content = View.inflate(builder.getContext(), R.layout.set_playback_speed, null);
		Slider slider = content.findViewById(R.id.playback_speed_bar);
		TextView label = content.findViewById(R.id.playback_speed_label);
		int tenths = Math.max(5, Math.min(30, Math.round(service.getPlaybackSpeed() * 10)));
		slider.setValue(tenths);
		label.setText(getString(R.string.player_speed_value, tenths / 10f));
		slider.setLabelFormatter(value -> getString(R.string.player_speed_value, value / 10f));
		slider.addOnChangeListener((bar, value, fromUser) -> {
			label.setText(getString(R.string.player_speed_value, value / 10f));
			if (fromUser) setPlaybackSpeed(value / 10f);
		});

		AlertDialog dialog = builder.setTitle(R.string.player_speed)
				.setView(content)
				.setPositiveButton(R.string.common_close, null)
				.create();
		ViewGroup presets = content.findViewById(R.id.playback_speed_buttons);
		for (int i = 0; i < presets.getChildCount(); i++) {
			TextView preset = (TextView) presets.getChildAt(i);
			float speed = Float.parseFloat((String) preset.getTag());
			preset.setText(getString(R.string.player_speed_value, speed));
			preset.setOnClickListener(v -> {
				setPlaybackSpeed(speed);
				dialog.dismiss();
			});
		}
		dialog.show();
	}

	private void setPlaybackSpeed(float playbackSpeed) {
		DownloadService downloadService = getDownloadService();
		if (downloadService == null) {
			return;
		}

		downloadService.setPlaybackSpeed(playbackSpeed);
		updateTitle();
	}
}

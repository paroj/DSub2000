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

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import android.os.Bundle;
import androidx.recyclerview.widget.ItemTouchHelper;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.adapter.SectionAdapter;
import github.paroj.dsub2000.domain.MusicDirectory;
import github.paroj.dsub2000.service.DownloadFile;
import github.paroj.dsub2000.service.DownloadService;
import github.paroj.dsub2000.service.MusicService;
import github.paroj.dsub2000.util.DownloadFileItemHelperCallback;
import github.paroj.dsub2000.util.ProgressListener;
import github.paroj.dsub2000.util.SilentBackgroundTask;
import github.paroj.dsub2000.util.Util;
import github.paroj.dsub2000.adapter.DownloadFileAdapter;
import github.paroj.dsub2000.view.UpdateView;

public class DownloadFragment extends SelectRecyclerFragment<DownloadFile> implements SectionAdapter.OnItemClickedListener<DownloadFile> {
	private long currentRevision;
	private final Runnable updateDownloads = new Runnable() {
		@Override
		public void run() {
			update();
			rootView.postDelayed(this, 1000);
		}
	};

	public DownloadFragment() {
		serialize = false;
		pullToRefresh = false;
	}

	@Override
	public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle bundle) {
		super.onCreateView(inflater, container, bundle);

		ItemTouchHelper touchHelper = new ItemTouchHelper(new DownloadFileItemHelperCallback(this, false));
		touchHelper.attachToRecyclerView(recyclerView);

		return rootView;
	}

	@Override
	public void onStart() {
		super.onStart();

		rootView.post(updateDownloads);
	}

	@Override
	public void onStop() {
		rootView.removeCallbacks(updateDownloads);
		super.onStop();
	}

	@Override
	public void setEmpty(boolean empty) {
		if (empty) {
			showEmpty(R.drawable.ic_menu_download, R.string.downloads_empty,
					R.string.browse_library, v -> context.browseLibrary());
		} else {
			super.setEmpty(false);
		}
		context.supportInvalidateOptionsMenu();
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
		super.onCreateOptionsMenu(menu, inflater);
		MenuItem clear = menu.findItem(R.id.menu_remove_all);
		if (clear != null) clear.setVisible(objects != null && !objects.isEmpty());
	}

	@Override
	public void onFinishRefresh() {
		super.onFinishRefresh();
		context.supportInvalidateOptionsMenu();
	}

	@Override
	public int getOptionsMenu() {
		return R.menu.downloading;
	}

	@Override
	public SectionAdapter getAdapter(List<DownloadFile> objs) {
		return new DownloadFileAdapter(context, objs, this);
	}

	@Override
	public List<DownloadFile> getObjects(MusicService musicService, boolean refresh, ProgressListener listener) throws Exception {
		DownloadService downloadService = getDownloadService();
		if(downloadService == null) {
			return new ArrayList<DownloadFile>();
		}

		List<DownloadFile> songList = new ArrayList<DownloadFile>();
		songList.addAll(downloadService.getBackgroundDownloads());
		currentRevision = downloadService.getDownloadListUpdateRevision();
		return songList;
	}

	@Override
	public int getTitleResource() {
		return R.string.button_bar_downloading;
	}

	@Override
	public void onItemClicked(UpdateView<DownloadFile> updateView, DownloadFile item) {

	}

	@Override
	public void onCreateContextMenu(Menu menu, MenuInflater menuInflater, UpdateView<DownloadFile> updateView, DownloadFile downloadFile) {
		MusicDirectory.Entry selectedItem = downloadFile.getSong();
		onCreateContextMenuSupport(menu, menuInflater, updateView, selectedItem);
		if(!selectedItem.isVideo() && !Util.isOffline(context)) {
			menu.removeItem(R.id.song_menu_remove_playlist);
		}

		recreateContextMenu(menu);
	}

	@Override
	public boolean onContextItemSelected(MenuItem menuItem, UpdateView<DownloadFile> updateView, DownloadFile downloadFile) {
		MusicDirectory.Entry selectedItem = downloadFile.getSong();
		return onContextItemSelected(menuItem, selectedItem);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem menuItem) {
		if(super.onOptionsItemSelected(menuItem)) {
			return true;
		}

		if (menuItem.getItemId() != R.id.menu_remove_all) return false;
		new MaterialAlertDialogBuilder(context)
				.setTitle(R.string.downloads_cancel)
				.setNegativeButton(R.string.common_cancel, null)
				.setPositiveButton(R.string.download_menu_remove_all, (dialog, which) -> cancelDownloads())
				.show();
		return true;
	}

	private void cancelDownloads() {
		DownloadService service = getDownloadService();
		if (service == null) return;
		new SilentBackgroundTask<Void>(context) {
			@Override
			protected Void doInBackground() throws Throwable {
				service.clearBackground();
				return null;
			}

			@Override
			protected void done(Void result) {
				if (isAdded() && getView() != null) update();
			}
		}.execute();
	}

	private void update() {
		DownloadService downloadService = getDownloadService();
		if (downloadService == null || objects == null) {
			return;
		}

		if (currentRevision != downloadService.getDownloadListUpdateRevision()) {
			// A list that was initially empty has no adapter yet.
			if (objects.isEmpty()) {
				currentRevision = downloadService.getDownloadListUpdateRevision();
				if (!downloadService.getBackgroundDownloads().isEmpty()) refresh(false);
				return;
			}
			List<DownloadFile> downloadFileList = downloadService.getBackgroundDownloads();
			objects.clear();
			objects.addAll(downloadFileList);
			adapter.notifyDataSetChanged();
			if (objects.isEmpty()) setEmpty(true);

			currentRevision = downloadService.getDownloadListUpdateRevision();
		}
	}
}

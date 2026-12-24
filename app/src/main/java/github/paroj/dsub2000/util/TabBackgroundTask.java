package github.paroj.dsub2000.util;

import github.paroj.dsub2000.fragments.SubsonicFragment;

public abstract class TabBackgroundTask<T> extends ProgressTask<T> {
    private final SubsonicFragment tabFragment;

    public TabBackgroundTask(SubsonicFragment fragment) {
        super(fragment.getActivity());
        tabFragment = fragment;
    }

    @Override protected boolean canDeliver() {
        return tabFragment.isAdded();
    }

    @Override protected void showProgress() {
        tabFragment.setProgressVisible(true);
    }

    @Override protected void dismissProgress() {
        tabFragment.setProgressVisible(false);
    }

    @Override protected void showMessage(String message) {
        tabFragment.updateProgress(message);
    }
}

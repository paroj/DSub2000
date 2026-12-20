package github.paroj.dsub2000.util;

import github.paroj.dsub2000.fragments.SubsonicFragment;

/**
 * @author Sindre Mehus
 * @version $Id$
 */
public abstract class TabBackgroundTask<T> extends BackgroundTask<T> {

    private final SubsonicFragment tabFragment;

    public TabBackgroundTask(SubsonicFragment fragment) {
        super(fragment.getActivity());
        tabFragment = fragment;
    }

    @Override
    public void execute() {
        tabFragment.setProgressVisible(true);

        super.execute();
    }

    @Override
    protected void hideProgress() {
        tabFragment.setProgressVisible(false);
    }

	@Override
    public boolean isCancelled() {
        return !tabFragment.isAdded() || cancelled.get();
    }

    @Override
    public void updateProgress(final String message) {
        getHandler().post(() -> {
            if (!isCancelled()) tabFragment.updateProgress(message);
        });
    }
}

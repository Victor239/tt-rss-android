package org.fox.ttrss;

import android.app.Activity;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.DiffUtil;

import com.google.android.material.progressindicator.CircularProgressIndicator;

import org.fox.ttrss.types.Feed;
import org.fox.ttrss.util.TreeLinesDecoration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class RootCategoriesFragment extends FeedsFragment {
    private static final String TAG = RootCategoriesFragment.class.getSimpleName();

    private static final String PREF_EXPANDED_CATS    = "tree_expanded_cats";
    private static final String PREF_CATS_CHECKED     = "tree_cat_checked";
    private static final String PREF_CATS_HAS_CHILDREN = "tree_cat_has_children";

    // In-memory child list cache (lost on app kill; ok — existence is tracked separately)
    private final Map<Integer, List<Feed>> m_childCache = new HashMap<>();

    // Persistent knowledge: which category IDs have been checked, and which have children
    private final Set<Integer> m_knownChecked     = new HashSet<>();
    private final Set<Integer> m_knownHasChildren = new HashSet<>();

    private final Set<Integer> m_expandedCats  = new HashSet<>();
    private final Set<Integer> m_pendingFetches = new HashSet<>();

    private List<Feed> m_treeList      = new ArrayList<>();
    private List<Feed> m_lastRootFeeds = new ArrayList<>();

    @Override
    protected FeedsModel getModel() {
        return new ViewModelProvider(this).get(RootCategoriesModel.class);
    }

    @Override
    public void onAttach(Activity activity) {
        super.onAttach(activity);
        loadExpandedState();
        loadChildrenCache();
    }

    // -----------------------------------------------------------------------------------------
    // Persistence helpers
    // -----------------------------------------------------------------------------------------

    private void loadExpandedState() {
        Set<String> stored = m_prefs.getStringSet(PREF_EXPANDED_CATS, new HashSet<>());
        m_expandedCats.clear();
        for (String s : stored) {
            try { m_expandedCats.add(Integer.parseInt(s)); }
            catch (NumberFormatException ignored) {}
        }
    }

    private void saveExpandedState() {
        Set<String> out = new HashSet<>();
        for (int id : m_expandedCats) out.add(String.valueOf(id));
        m_prefs.edit().putStringSet(PREF_EXPANDED_CATS, out).apply();
    }

    private void loadChildrenCache() {
        Set<String> checked     = m_prefs.getStringSet(PREF_CATS_CHECKED, new HashSet<>());
        Set<String> hasChildren = m_prefs.getStringSet(PREF_CATS_HAS_CHILDREN, new HashSet<>());
        for (String s : checked)     { try { m_knownChecked.add(Integer.parseInt(s)); }     catch (NumberFormatException ignored) {} }
        for (String s : hasChildren) { try { m_knownHasChildren.add(Integer.parseInt(s)); } catch (NumberFormatException ignored) {} }
    }

    private void saveChildrenCache() {
        Set<String> checked     = new HashSet<>();
        Set<String> hasChildren = new HashSet<>();
        for (int id : m_knownChecked)     checked.add(String.valueOf(id));
        for (int id : m_knownHasChildren) hasChildren.add(String.valueOf(id));
        m_prefs.edit()
                .putStringSet(PREF_CATS_CHECKED, checked)
                .putStringSet(PREF_CATS_HAS_CHILDREN, hasChildren)
                .apply();
    }

    // -----------------------------------------------------------------------------------------
    // Lifecycle / view setup
    // -----------------------------------------------------------------------------------------

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             android.os.Bundle savedInstanceState) {
        View v = super.onCreateView(inflater, container, savedInstanceState);
        if (isTreeMode()) {
            m_adapter = new TreeCategoriesAdapter();
            m_list.setAdapter(m_adapter);
            m_list.addItemDecoration(new TreeLinesDecoration(() -> m_treeList, 16f, getContext()));
        }
        return v;
    }

    @Override
    protected void onFeedsLoaded(List<Feed> loadedFeeds) {
        if (!isTreeMode()) {
            super.onFeedsLoaded(loadedFeeds);
            return;
        }
        m_lastRootFeeds = loadedFeeds;
        for (Feed f : loadedFeeds) f.depth = 0;
        buildTreeList();
    }

    // -----------------------------------------------------------------------------------------
    // Tree list building
    // -----------------------------------------------------------------------------------------

    private void buildTreeList() {
        m_treeList = new ArrayList<>();

        for (Feed root : m_lastRootFeeds) {
            if (!root.is_cat) {
                m_treeList.add(root);
                continue;
            }

            boolean inPending  = m_pendingFetches.contains(root.id);
            boolean isChecked  = m_knownChecked.contains(root.id);
            boolean isExpanded = m_expandedCats.contains(root.id);
            boolean cacheHit   = m_childCache.containsKey(root.id);
            // willFetch: not already in flight, AND (never checked OR expanded with evicted cache)
            boolean willFetch  = !inPending && (!isChecked || (isExpanded && !cacheHit));

            root.depth             = 0;
            root.hasChildren       = m_knownHasChildren.contains(root.id);
            root.isLoadingChildren = inPending || willFetch;
            root.isExpanded        = isExpanded;
            m_treeList.add(new Feed(root)); // snapshot copy so DiffUtil gets independent before/after

            if (willFetch) {
                fetchChildCategories(root.id);
            } else if (isExpanded && cacheHit) {
                insertChildrenRecursive(m_childCache.get(root.id), 1);
            }
        }

        m_treeList.add(new Feed(Feed.TYPE_DIVIDER));
        m_treeList.add(new Feed(Feed.TYPE_TOGGLE_UNREAD, getString(R.string.unread_only), true));
        m_treeList.add(new Feed(Feed.TYPE_SETTINGS, getString(R.string.preferences), true));

        m_adapter.submitList(new ArrayList<>(m_treeList));
    }

    private void insertChildrenRecursive(List<Feed> children, int depth) {
        for (Feed child : children) {
            boolean inPending  = m_pendingFetches.contains(child.id);
            boolean isChecked  = m_knownChecked.contains(child.id);
            boolean isExpanded = m_expandedCats.contains(child.id);
            boolean cacheHit   = m_childCache.containsKey(child.id);
            boolean willFetch  = !inPending && (!isChecked || (isExpanded && !cacheHit));

            child.depth             = depth;
            child.hasChildren       = m_knownHasChildren.contains(child.id);
            child.isLoadingChildren = inPending || willFetch;
            child.isExpanded        = isExpanded;
            m_treeList.add(new Feed(child)); // snapshot copy

            if (willFetch) {
                fetchChildCategories(child.id);
            } else if (isExpanded && cacheHit) {
                insertChildrenRecursive(m_childCache.get(child.id), depth + 1);
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Fetch + expand/collapse
    // -----------------------------------------------------------------------------------------

    private void fetchChildCategories(int catId) {
        if (m_pendingFetches.contains(catId)) return;
        m_pendingFetches.add(catId);
        // No rebuildTree() here — the caller (buildTreeList) already set isLoadingChildren=true
        // via the willFetch pre-computation, avoiding re-entrant buildTreeList calls.

        ((RootCategoriesModel) getModel()).loadChildCategories(catId, feeds -> {
            if (!isAdded()) return;
            m_pendingFetches.remove(catId);
            m_childCache.put(catId, feeds);
            m_knownChecked.add(catId);
            if (!feeds.isEmpty()) m_knownHasChildren.add(catId);
            saveChildrenCache();
            rebuildTree(); // spinner → chevron or GONE
        });
    }

    private void rebuildTree() {
        if (isAdded()) buildTreeList();
    }

    private void onExpandToggle(Feed cat) {
        if (m_expandedCats.contains(cat.id)) {
            m_expandedCats.remove(cat.id);
            removeDescendantsFromExpanded(cat.id);
        } else {
            m_expandedCats.add(cat.id);
        }
        saveExpandedState();
        rebuildTree();
    }

    private void removeDescendantsFromExpanded(int catId) {
        List<Feed> children = m_childCache.get(catId);
        if (children == null) return;
        for (Feed child : children) {
            m_expandedCats.remove(child.id);
            removeDescendantsFromExpanded(child.id);
        }
    }

    private boolean isTreeMode() {
        return m_prefs != null && m_prefs.getBoolean("tree_cats_menu", false);
    }

    // -----------------------------------------------------------------------------------------
    // Inner classes
    // -----------------------------------------------------------------------------------------

    protected class TreeFeedViewHolder extends FeedViewHolder {
        View depthSpacer;
        ImageButton expandToggle;
        CircularProgressIndicator loadingSpinner;

        public TreeFeedViewHolder(@NonNull View itemView) {
            super(itemView);
            depthSpacer    = itemView.findViewById(R.id.depth_spacer);
            expandToggle   = itemView.findViewById(R.id.expand_toggle);
            loadingSpinner = itemView.findViewById(R.id.expand_loading);
        }
    }

    protected class TreeCategoriesAdapter extends FeedsAdapter {
        public static final int VIEW_TREE_CAT = 3;

        protected TreeCategoriesAdapter() {
            super(new TreeFeedDiffCallback());
        }

        @Override
        public int getItemViewType(int position) {
            Feed feed = getItem(position);
            if (feed.id == Feed.TYPE_GOBACK)        return VIEW_GOBACK;
            if (feed.id == Feed.TYPE_DIVIDER)        return VIEW_DIVIDER;
            if (feed.id == Feed.TYPE_TOGGLE_UNREAD)  return VIEW_TOGGLE_UNREAD;
            if (feed.is_cat && feed.id > Feed.TYPE_SENTINEL) return VIEW_TREE_CAT;
            return super.getItemViewType(position);
        }

        @NonNull
        @Override
        public FeedViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == VIEW_TREE_CAT) {
                return new TreeFeedViewHolder(
                        LayoutInflater.from(parent.getContext())
                                .inflate(R.layout.feeds_row_tree_cat, parent, false));
            }
            return super.onCreateViewHolder(parent, viewType);
        }

        @Override
        public void onBindViewHolder(@NonNull FeedViewHolder holder, int position) {
            if (holder instanceof TreeFeedViewHolder) {
                bindTreeCatRow((TreeFeedViewHolder) holder, getItem(position));
            } else {
                super.onBindViewHolder(holder, position);
            }
        }
    }

    private void bindTreeCatRow(TreeFeedViewHolder h, Feed feed) {
        // Indentation
        if (h.depthSpacer != null) {
            int indentPx = (int) TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 16f * feed.depth,
                    getResources().getDisplayMetrics());
            ViewGroup.LayoutParams lp = h.depthSpacer.getLayoutParams();
            lp.width = indentPx;
            h.depthSpacer.setLayoutParams(lp);
        }

        // Folder icon: depth 0 only
        if (h.icon != null) {
            if (feed.depth == 0) {
                h.icon.setVisibility(View.VISIBLE);
                h.icon.setImageResource(getIconForFeed(feed));
            } else {
                h.icon.setVisibility(View.GONE);
            }
        }

        if (h.title != null) h.title.setText(feed.title);

        if (h.unreadCounter != null) {
            h.unreadCounter.setText(String.valueOf(feed.unread));
            h.unreadCounter.setVisibility(feed.unread > 0 ? View.VISIBLE : View.INVISIBLE);
        }

        // Right-side slot: spinner XOR chevron XOR nothing
        boolean isLoading  = feed.isLoadingChildren;
        boolean isExpanded = feed.isExpanded;
        boolean isLeaf     = m_knownChecked.contains(feed.id) && !m_knownHasChildren.contains(feed.id);

        if (h.loadingSpinner != null) {
            h.loadingSpinner.setVisibility(isLoading ? View.VISIBLE : View.GONE);
        }

        if (h.expandToggle != null) {
            if (isLoading || isLeaf) {
                h.expandToggle.setVisibility(View.GONE);
            } else {
                h.expandToggle.setVisibility(View.VISIBLE);
                h.expandToggle.setRotation(isExpanded ? 90f : 0f);
                h.expandToggle.setOnClickListener(v -> onExpandToggle(feed));
            }
        }

        h.view.setOnClickListener(v -> {
            Feed tmpFeed = new Feed(feed);
            // In tree mode always open headlines directly — don't enter the old sub-navigation view
            if (!neverOpenHeadlines(feed))
                tmpFeed.always_open_headlines = true;
            m_activity.onFeedSelected(tmpFeed);
        });

        h.view.setOnLongClickListener(v -> {
            if (feed.id > Feed.TYPE_SENTINEL && feed.id != Feed.ALL_ARTICLES)
                m_list.showContextMenuForChild(v);
            return true;
        });
    }

    private static class TreeFeedDiffCallback extends DiffUtil.ItemCallback<Feed> {
        @Override
        public boolean areItemsTheSame(@NonNull Feed oldItem, @NonNull Feed newItem) {
            return oldItem.id == newItem.id && oldItem.is_cat == newItem.is_cat
                    && oldItem.depth == newItem.depth;
        }

        @Override
        public boolean areContentsTheSame(@NonNull Feed oldItem, @NonNull Feed newItem) {
            return oldItem.id == newItem.id
                    && oldItem.is_cat == newItem.is_cat
                    && oldItem.depth == newItem.depth
                    && oldItem.hasChildren == newItem.hasChildren
                    && oldItem.isLoadingChildren == newItem.isLoadingChildren
                    && oldItem.isExpanded == newItem.isExpanded
                    && oldItem.title.equals(newItem.title)
                    && oldItem.unread == newItem.unread;
        }
    }
}

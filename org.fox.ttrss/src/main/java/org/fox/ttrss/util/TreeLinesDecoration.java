package org.fox.ttrss.util;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.fox.ttrss.types.Feed;

import java.util.List;
import java.util.function.Supplier;

public class TreeLinesDecoration extends RecyclerView.ItemDecoration {

    private final Supplier<List<Feed>> m_listSupplier;
    private final float m_indentPx;
    private final Paint m_paint;

    public TreeLinesDecoration(Supplier<List<Feed>> listSupplier, float indentDp, Context ctx) {
        m_listSupplier = listSupplier;
        m_indentPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, indentDp,
                ctx.getResources().getDisplayMetrics());

        TypedValue tv = new TypedValue();
        ctx.getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurface, tv, true);
        int color = ctx.getResources().getColor(tv.resourceId, ctx.getTheme());

        m_paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        m_paint.setColor(color);
        m_paint.setAlpha((int) (255 * 0.35f));
        m_paint.setStrokeWidth(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1.5f,
                ctx.getResources().getDisplayMetrics()));
        m_paint.setStyle(Paint.Style.STROKE);
    }

    @Override
    public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        List<Feed> list = m_listSupplier.get();
        if (list == null || list.isEmpty()) return;

        int childCount = parent.getChildCount();
        for (int i = 0; i < childCount; i++) {
            View view = parent.getChildAt(i);
            int position = parent.getChildAdapterPosition(view);
            if (position < 0 || position >= list.size()) continue;

            Feed feed = list.get(position);

            // Only draw lines for category items with depth >= 1
            if (feed.depth < 1 || !feed.is_cat) continue;

            // Account for the item view's own paddingLeft so lines are centered within
            // each depth's indent band and elbows reach the content start.
            float itemPaddingLeft = view.getPaddingLeft();

            // lineX is the midpoint of this item's indent band (the parent's depth level)
            float lineX = parent.getPaddingLeft() + itemPaddingLeft
                    + m_indentPx * feed.depth - m_indentPx / 2f;
            float centerY = view.getTop() + view.getHeight() / 2f;

            // Determine if this is the last child at this depth under its parent
            boolean isLastChild = isLastChildAtDepth(list, position, feed.depth);

            // Vertical line: from top of view down to centerY (last child) or bottom of view
            float vertBottom = isLastChild ? centerY : view.getBottom();
            c.drawLine(lineX, view.getTop(), lineX, vertBottom, m_paint);

            // Horizontal elbow from the vertical line to the content start
            c.drawLine(lineX, centerY, lineX + m_indentPx / 2f, centerY, m_paint);

            // For non-last children, also draw vertical lines for all ancestor levels
            // that still have more siblings (connects ancestor parent lines downward)
            drawAncestorLines(c, list, position, feed.depth, view, parent, itemPaddingLeft);
        }
    }

    /**
     * Draws continuation vertical lines for ancestor depths that still have more siblings below.
     * This ensures that multi-level trees show continuous vertical lines through intermediate rows.
     */
    private void drawAncestorLines(Canvas c, List<Feed> list, int position, int depth,
                                   View view, RecyclerView parent, float itemPaddingLeft) {
        for (int ancestorDepth = 1; ancestorDepth < depth; ancestorDepth++) {
            if (!isLastChildAtDepthForAncestor(list, position, ancestorDepth)) {
                float ancestorLineX = parent.getPaddingLeft() + itemPaddingLeft
                        + m_indentPx * ancestorDepth - m_indentPx / 2f;
                c.drawLine(ancestorLineX, view.getTop(), ancestorLineX, view.getBottom(), m_paint);
            }
        }
    }

    /**
     * Returns true if the item at `position` is the last item at `depth` before the depth decreases.
     */
    private boolean isLastChildAtDepth(List<Feed> list, int position, int depth) {
        for (int j = position + 1; j < list.size(); j++) {
            Feed next = list.get(j);
            if (next.depth < depth) return true;
            if (next.depth == depth) return false;
        }
        return true;
    }

    /**
     * For an item at `position`, checks whether the ancestor at `ancestorDepth` still has
     * more siblings after this subtree — i.e., whether a vertical continuation line is needed
     * at that ancestor's indent level.
     */
    private boolean isLastChildAtDepthForAncestor(List<Feed> list, int position, int ancestorDepth) {
        // Scan forward: if we encounter a feed at ancestorDepth before reaching a shallower depth,
        // then the ancestor still has siblings — return false (not last).
        for (int j = position + 1; j < list.size(); j++) {
            Feed next = list.get(j);
            if (next.depth < ancestorDepth) return true;
            if (next.depth == ancestorDepth) return false;
        }
        return true;
    }
}

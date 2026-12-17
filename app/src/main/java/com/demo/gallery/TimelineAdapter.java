package com.demo.gallery;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

public class TimelineAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private final List<TLItem> items;
    private final ThumbLoader loader;

    public TimelineAdapter(List<TLItem> items, ThumbLoader loader) {
        this.items = items;
        this.loader = loader;
    }

    public int getTypeOf(int pos) {
        return pos >= 0 && pos < items.size() ? items.get(pos).type : TLItem.TYPE_PHOTO;
    }

    public boolean isHeader(int pos) {
        return pos >= 0 && pos < items.size() && items.get(pos).isHeader();
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position).type;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        switch (viewType) {
            case TLItem.TYPE_YEAR:
                return new HeaderVH(inf.inflate(R.layout.item_year, parent, false));
            case TLItem.TYPE_MONTH:
                return new HeaderVH(inf.inflate(R.layout.item_month, parent, false));
            case TLItem.TYPE_DAY:
                return new DayVH(inf.inflate(R.layout.item_day, parent, false));
            default:
                return new PhotoVH(inf.inflate(R.layout.item_photo, parent, false));
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int position) {
        TLItem it = items.get(position);
        switch (it.type) {
            case TLItem.TYPE_YEAR:
            case TLItem.TYPE_MONTH:
                ((HeaderVH) h).text.setText(it.text);
                break;
            case TLItem.TYPE_DAY:
                ((DayVH) h).num.setText(it.text);
                ((DayVH) h).sub.setText(it.subText);
                break;
            case TLItem.TYPE_PHOTO:
                bindPhoto((PhotoVH) h, it.photo);
                break;
        }
    }

    private void bindPhoto(PhotoVH vh, PhotoInfo p) {
        vh.photoView.setBackgroundColor(p.seedColor);
        vh.photoView.setImageBitmap(null);
        final int sizePx = Math.max(Math.round(vh.photoView.getResources().getDisplayMetrics().density * 220), 240);
        loader.load(p, sizePx, bmp -> {
            if (bmp == null) return;
            vh.photoView.setImageBitmap(bmp);
        });
    }

    public TLItem itemAt(int pos) { return items.get(pos); }

    /** 整表替换（数据一次性到位） */
    public void replaceAll(List<TLItem> newItems) {
        items.clear();
        items.addAll(newItems);
        notifyDataSetChanged();
    }

    // ---------- VH ----------

    static class HeaderVH extends RecyclerView.ViewHolder {
        final TextView text;
        HeaderVH(View v) { super(v); text = v.findViewById(R.id.text); }
    }

    static class DayVH extends RecyclerView.ViewHolder {
        final TextView num, sub;
        DayVH(View v) {
            super(v);
            num = v.findViewById(R.id.day_num);
            sub = v.findViewById(R.id.day_sub);
        }
    }

    static class PhotoVH extends RecyclerView.ViewHolder {
        final android.widget.ImageView photoView;
        int token = 0;
        PhotoVH(View v) {
            super(v);
            photoView = (android.widget.ImageView) v;
        }
    }
}

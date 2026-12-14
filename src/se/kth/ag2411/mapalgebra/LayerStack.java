package se.kth.ag2411.mapalgebra;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class LayerStack {
    private final List<Entry> entries = new ArrayList<>();

    public Entry add(Layer layer) {
        Entry entry = new Entry(layer);
        entries.add(0, entry);
        return entry;
    }

    public Entry addResultAboveInputs(Layer result, List<Entry> inputs) {
        if (result == null || inputs == null || inputs.isEmpty()) {
            throw new IllegalArgumentException("An operation result and at least one input are required.");
        }
        int insertionIndex = entries.size();
        for (Entry input : inputs) {
            int inputIndex = entries.indexOf(input);
            if (input == null || inputIndex < 0) {
                throw new IllegalArgumentException("Operation inputs must belong to this layer stack.");
            }
            insertionIndex = Math.min(insertionIndex, inputIndex);
        }
        Entry resultEntry = new Entry(result);
        entries.add(insertionIndex, resultEntry);
        for (Entry input : inputs) {
            input.setVisible(false);
        }
        return resultEntry;
    }

    public boolean move(int fromIndex, int toIndex) {
        if (fromIndex < 0 || fromIndex >= entries.size() || toIndex < 0 || toIndex >= entries.size()) {
            return false;
        }
        if (fromIndex == toIndex) {
            return true;
        }
        Entry entry = entries.remove(fromIndex);
        entries.add(toIndex, entry);
        return true;
    }

    public int indexOf(Entry entry) {
        return entries.indexOf(entry);
    }

    public boolean contains(Entry entry) {
        return entries.contains(entry);
    }

    public List<Entry> getEntries() {
        return Collections.unmodifiableList(entries);
    }

    public int size() {
        return entries.size();
    }

    public static final class Entry {
        private final Layer layer;
        private Palette palette = Palette.VIRIDIS;
        private boolean visible = true;

        private Entry(Layer layer) {
            this.layer = layer;
        }

        public Layer getLayer() {
            return layer;
        }

        public String getName() {
            return layer.name;
        }

        public Palette getPalette() {
            return palette;
        }

        public void setPalette(Palette palette) {
            if (palette == null) {
                throw new IllegalArgumentException("Layer palette cannot be null.");
            }
            this.palette = palette;
        }

        public boolean isVisible() {
            return visible;
        }

        public void setVisible(boolean visible) {
            this.visible = visible;
        }

    }

    public enum Palette {
        VIRIDIS, CYCLIC_SPECTRUM
    }

}
package com.babbur.waypointer.screen;

import java.util.ArrayList;
import java.util.Objects;

/** A bounded undo/redo stack of editor snapshots; recording an unchanged state is a no-op. */
final class EditHistory<T> {
    /** Undo steps kept, not counting the current state. */
    static final int MAX_UNDO_STEPS = 50;

    private final ArrayList<T> states = new ArrayList<>();
    private int index;
    /** The continuing edit the newest step belongs to, or null when the next record starts a step. */
    private Object continuing;

    EditHistory(T initial) { states.add(initial); }

    void record(T state) {
        if (push(state)) continuing = null;
    }

    /**
     * Records one step of a continuing edit, such as a keystroke in a text field. Records that
     * follow each other with the same {@code edit} are a single undo step holding the latest
     * state, so typing a name does not push every other edit off the stack.
     */
    void recordContinuing(Object edit, T state) {
        boolean continues = edit.equals(continuing) && index > 0 && index == states.size() - 1;
        if (!continues) {
            if (push(state)) continuing = edit;
            return;
        }
        if (Objects.equals(states.get(index - 1), state)) {
            // Back where the edit began: there is nothing left to undo.
            states.remove(index);
            index--;
            continuing = null;
            return;
        }
        states.set(index, state);
    }

    private boolean push(T state) {
        if (Objects.equals(states.get(index), state)) return false;
        states.subList(index + 1, states.size()).clear();
        states.add(state);
        if (states.size() > MAX_UNDO_STEPS + 1) states.removeFirst();
        index = states.size() - 1;
        return true;
    }

    boolean canUndo() { return index > 0; }
    boolean canRedo() { return index + 1 < states.size(); }

    T undo() {
        continuing = null;
        if (canUndo()) index--;
        return states.get(index);
    }

    T redo() {
        continuing = null;
        if (canRedo()) index++;
        return states.get(index);
    }
}

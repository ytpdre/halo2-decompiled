// Lay out the touch controls and track one finger per control until it lifts.
// The first sixteen places follow Pad.key, including the four directions.
package io.github.kirklandsig.halo2port;

import android.content.Context;
import android.content.SharedPreferences;

final class Touch {
    static final int UP = 0, DOWN = 1, LEFT = 2, RIGHT = 3;
    static final int START = 4, BACK = 5, CROUCH = 6, ZOOM = 7;
    static final int A = 8, B = 9, X = 10, Y = 11;
    static final int NEXT = 12, LIGHT = 13, GRENADE = 14, FIRE = 15;
    static final int MOVE = 16, LOOK = 17;
    // A second pair of triggers for the left thumb. They press the same two
    // bits as FIRE and GRENADE but keep a place and a size of their own, so the
    // left thumb can shoot while the right one aims or looks around.
    static final int LEFT_FIRE = 18, LEFT_GRENADE = 19;
    // Every place that is a button: the sixteen controls above and the two
    // mirrors. MOVE and LOOK are zones that fire on any empty touch.
    static final int BUTTONS = LEFT_GRENADE + 1;

    static final class Place {
        float x, y, radius;
        int owner = -1;
        float lastX, lastY;
        long until;

        boolean contains(float px, float py) {
            float dx = px - x, dy = py - y;
            return dx * dx + dy * dy <= radius * radius;
        }
    }

    final Place[] places = new Place[BUTTONS];
    // The places and the radii the port chose, kept so an edited layout can be
    // applied over them and so a reset can find them again.
    private final float[] radius = new float[BUTTONS];
    private final Pad pad = new Pad(true);
    private float middle, pixelsPerMm;
    private float left, top, right, bottom;
    private float dx, dy;
    private boolean turning;
    private float sensitivity = 1;
    private int fingers;

    Touch() {
        for (int i = 0; i < places.length; i++)
            places[i] = new Place();
    }

    private void place(int index, float x, float y, float radius) {
        Place p = places[index];
        p.x = x;
        p.y = y;
        p.radius = radius;
    }

    // Place controls along the safe edges. Return the pixels per layout unit.
    // A unit is one millimetre unless the 96 by 60 layout needs to shrink.
    float layout(float left, float top, float right, float bottom, float screenPixelsPerMm) {
        middle = (left + right) / 2;
        pixelsPerMm = screenPixelsPerMm;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        float unit = Math.min(screenPixelsPerMm, Math.min((right - left) / 96, (bottom - top) / 60));
        place(BACK, left + 5 * unit, top + 5 * unit, 4.5f * unit);
        place(LIGHT, left + 16 * unit, top + 5 * unit, 4.5f * unit);
        place(UP, left + 11 * unit, top + 16 * unit, 4.5f * unit);
        place(LEFT, left + 4.5f * unit, top + 23 * unit, 4.5f * unit);
        place(RIGHT, left + 17.5f * unit, top + 23 * unit, 4.5f * unit);
        place(DOWN, left + 11 * unit, top + 30 * unit, 4.5f * unit);
        place(CROUCH, left + 5 * unit, bottom - 5 * unit, 5 * unit);
        place(MOVE, left + 23 * unit, bottom - 18 * unit, 9 * unit);

        place(START, right - 5 * unit, top + 5 * unit, 4.5f * unit);
        place(NEXT, right - 16 * unit, top + 5 * unit, 4.5f * unit);
        place(ZOOM, right - 6 * unit, bottom - 45 * unit, 5 * unit);
        place(FIRE, right - 7 * unit, bottom - 32 * unit, 7 * unit);
        place(GRENADE, right - 21 * unit, bottom - 32 * unit, 6 * unit);
        place(Y, right - 13.5f * unit, bottom - 19 * unit, 5 * unit);
        place(X, right - 22 * unit, bottom - 12 * unit, 5 * unit);
        place(B, right - 5 * unit, bottom - 12 * unit, 5 * unit);
        place(A, right - 13.5f * unit, bottom - 5 * unit, 5 * unit);
        place(LOOK, right - 39 * unit, bottom - 18 * unit, 9 * unit);
        // The left-hand triggers sit above the stick, clear of crouch.
        place(LEFT_FIRE, left + 7 * unit, bottom - 41 * unit, 6.5f * unit);
        place(LEFT_GRENADE, left + 22 * unit, bottom - 41 * unit, 5.5f * unit);
        for (int i = 0; i < BUTTONS; i++)
            radius[i] = places[i].radius;
        return unit;
    }

    // Put a saved or just-edited layout over the places chosen above. A button
    // the player moved keeps its fraction of the safe area; every button takes
    // the size scale the player chose.
    void applyLayout(Layout layout) {
        for (int i = 0; i < BUTTONS; i++) {
            Place p = places[i];
            if (layout.set(i)) {
                p.x = left + layout.x(i) * (right - left);
                p.y = top + layout.y(i) * (bottom - top);
            }
            p.radius = radius[i] * layout.scale();
        }
    }

    // The button nearest a finger, for the layout editor: -1 when the finger
    // is not on one. A slightly wider reach makes small buttons easy to grab.
    int nearest(float x, float y) {
        int best = -1;
        float closest = Float.MAX_VALUE;
        for (int i = 0; i < BUTTONS; i++) {
            float reach = Math.max(places[i].radius, 7 * pixelsPerMm);
            float dx = x - places[i].x, dy = y - places[i].y;
            float distance = dx * dx + dy * dy;
            if (distance <= reach * reach && distance < closest) {
                closest = distance;
                best = i;
            }
        }
        return best;
    }

    // Move one button while the editor drags it, kept inside the safe area.
    void dragPlace(int index, float x, float y) {
        Place p = places[index];
        p.x = Math.max(left + p.radius, Math.min(right - p.radius, x));
        p.y = Math.max(top + p.radius, Math.min(bottom - p.radius, y));
    }

    // Where a button sits now, as a fraction of the safe area.
    float fractionX(int index) { return (places[index].x - left) / (right - left); }

    float fractionY(int index) { return (places[index].y - top) / (bottom - top); }

    // Put one button at a fraction of the safe area, for the preset layouts.
    void placeAt(int index, float x, float y) {
        Place p = places[index];
        p.x = left + x * (right - left);
        p.y = top + y * (bottom - top);
    }

    // Buttons take priority. Anywhere else, the left half moves and the right half looks.
    int hit(float x, float y) {
        for (int i = 0; i < BUTTONS; i++)
            if (places[i].contains(x, y))
                return i;
        return x < middle ? MOVE : LOOK;
    }

    void down(int id, float x, float y, long now) {
        int index = hit(x, y);
        Place p = places[index];
        if (p.owner >= 0 || (fingers & (1 << id)) != 0)
            return;
        fingers |= 1 << id;
        p.owner = id;
        p.lastX = x;
        p.lastY = y;
        if (index == MOVE) {
            p.x = x;
            p.y = y;
        } else if (index != LOOK) {
            // Keep short taps down for about two frames from the first touch.
            // A finger still on the button holds it past that deadline.
            p.until = now + 66;
        }
    }

    boolean missing(int present) {
        return (fingers & ~present) != 0;
    }

    void move(int id, float x, float y) {
        for (int i = 0; i < places.length; i++) {
            Place p = places[i];
            if (p.owner != id)
                continue;
            // A finger can keep aiming while it holds either trigger.
            if (i == LOOK || i == GRENADE || i == FIRE) {
                dx += x - p.lastX;
                dy += y - p.lastY;
            } else if (i == MOVE) {
                pad.stick(Pad.LEFT_X, (x - p.x) / p.radius);
                pad.stick(Pad.LEFT_Y, (y - p.y) / p.radius);
            }
            p.lastX = x;
            p.lastY = y;
            return;
        }
    }

    void up(int id) {
        up(id, false);
    }

    void up(int id, boolean canceled) {
        fingers &= ~(1 << id);
        for (Place p : places) {
            if (p.owner == id) {
                p.owner = -1;
                if (canceled)
                    p.until = 0;
                if (p == places[MOVE])
                    centerMovement();
            }
        }
    }

    // Convert drag speed to right-stick position. Each axis reaches
    // full deflection at 80 mm/s, even on a scaled-down layout.
    void sample(float seconds) {
        // The slide factor lengthens or shortens the travel a full deflection
        // needs, so the same finger speed turns further or less far.
        float travel = pixelsPerMm * 80 * seconds;
        if (sensitivity > 0)
            travel /= sensitivity;
        pad.look(dx / travel, dy / travel);
        turning = dx != 0 || dy != 0;
        dx = dy = 0;
    }

    // Return true if the timer needs another sample. Keep it running while
    // a finger holds Look or either trigger, until the last drag returns
    // to neutral and until every short tap expires. Times are in milliseconds.
    boolean needsSample(long now) {
        if (places[LOOK].owner >= 0 || places[FIRE].owner >= 0 || places[GRENADE].owner >= 0)
            return true;
        if (turning || dx != 0 || dy != 0)
            return true;
        for (Place p : places)
            if (p.owner == -1 && p.until > now)
                return true;
        return false;
    }

    // Return the current pad state with short taps held until their deadlines.
    // The next snapshot overwrites the returned array.
    int[] snapshot(long now) {
        for (int i = 0; i < BUTTONS; i++) {
            Place p = places[i];
            pad.key(key(i), p.owner >= 0 || now < p.until);
        }
        return pad.snapshot();
    }

    // The mirrored triggers report the key of the trigger they copy.
    private static int key(int index) {
        if (index == LEFT_FIRE)
            return FIRE;
        if (index == LEFT_GRENADE)
            return GRENADE;
        return index;
    }

    // How far the same finger speed turns the view. 1 keeps the port's own
    // feel; larger values turn further, smaller ones turn less.
    void sensitivity(float value) { sensitivity = Math.max(.25f, Math.min(4, value)); }

    float sensitivity() { return sensitivity; }

    void cancel() {
        for (Place p : places) {
            p.owner = -1;
            p.until = 0;
        }
        fingers = 0;
        turning = false;
        dx = dy = 0;
        centerMovement();
        pad.look(0, 0);
    }

    private void centerMovement() {
        pad.stick(Pad.LEFT_X, 0);
        pad.stick(Pad.LEFT_Y, 0);
    }

    // Where the player dragged each touch button and how large the buttons are.
    static final class Layout {
    private static final String PLACES = "places";
    private static final String SCALE = "scale";
    private static final String FACTOR = "factor";

    private final SharedPreferences prefs;
    private final boolean[] set = new boolean[BUTTONS];
    private final float[] xs = new float[BUTTONS];
    private final float[] ys = new float[BUTTONS];
    private float scale = 1;
    private float factor = 1;

    Layout(Context context) {
        prefs = context.getSharedPreferences("touch", Context.MODE_PRIVATE);
        scale = prefs.getFloat(SCALE, 1);
        if (scale < .6f || scale > 2)
            scale = 1;
        factor = prefs.getFloat(FACTOR, 1);
        if (factor < .25f || factor > 4)
            factor = 1;
        String stored = prefs.getString(PLACES, "");
        if (stored == null)
            return;
        for (String entry : stored.split(";")) {
            if (entry.isEmpty())
                continue;
            String[] parts = entry.split(":");
            if (parts.length != 3)
                continue;
            try {
                int index = Integer.parseInt(parts[0]);
                float x = Float.parseFloat(parts[1]);
                float y = Float.parseFloat(parts[2]);
                if (index < 0 || index >= BUTTONS)
                    continue;
                set[index] = true;
                xs[index] = clamp(x);
                ys[index] = clamp(y);
            } catch (NumberFormatException bad) {
                // A damaged entry is skipped; the rest of the layout still loads.
            }
        }
    }

    boolean set(int index) { return index >= 0 && index < BUTTONS && set[index]; }

    float x(int index) { return xs[index]; }

    float y(int index) { return ys[index]; }

    float scale() { return scale; }

    void scale(float value) { scale = Math.max(.6f, Math.min(2, value)); }

    float sensitivity() { return factor; }

    void sensitivity(float value) { factor = Math.max(.25f, Math.min(4, value)); }

    void put(int index, float x, float y) {
        if (index < 0 || index >= BUTTONS)
            return;
        set[index] = true;
        xs[index] = clamp(x);
        ys[index] = clamp(y);
    }

    // Forget one button, for the preset layouts that put it back where the port wants.
    void clear(int index) {
        if (index < 0 || index >= BUTTONS)
            return;
        set[index] = false;
        xs[index] = 0;
        ys[index] = 0;
    }

    boolean custom() {
        for (int i = 0; i < BUTTONS; i++)
            if (set[i])
                return true;
        return false;
    }

    void save() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < BUTTONS; i++) {
            if (!set[i])
                continue;
            if (text.length() > 0)
                text.append(';');
            text.append(i).append(':').append(xs[i]).append(':').append(ys[i]);
        }
        prefs.edit().putString(PLACES, text.toString()).putFloat(SCALE, scale)
                .putFloat(FACTOR, factor).apply();
    }

    void reset() {
        for (int i = 0; i < BUTTONS; i++) {
            set[i] = false;
            xs[i] = 0;
            ys[i] = 0;
        }
        scale = 1;
        factor = 1;
        prefs.edit().remove(PLACES).remove(SCALE).remove(FACTOR).apply();
    }

    private static float clamp(float value) { return Math.max(0, Math.min(1, value)); }
    }
}

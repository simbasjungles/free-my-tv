package io.freemytv;

import java.util.List;
import java.util.Set;

/**
 * In Free My TV mode, a home screen or screensaver that isn't ours may be the person's own choice: the boot check
 * leaves it when its app is one of {@code theirs}, the apps they installed that are on now, minus the ones this mode
 * turns off (the TV's own home screen and screensaver as recorded at the switch, wherever the TV keeps them). A system
 * app's is never a choice: a TV update brings those back by itself, and that is what the check puts right (#526).
 */
final class TheirChoice {
    private TheirChoice() {}

    /** The app that holds HOME when it's theirs; null when it's ours, the TV's, unknown ("") or more than one. */
    static String home(String holder, String ours, Set<String> theirs) {
        if (holder == null || holder.isEmpty() || holder.equals(ours)) return null;
        return theirs.contains(holder) ? holder : null;
    }

    /** The app of the first screensaver ("package/service") that's theirs; null when none is. */
    static String saver(List<String> components, String ours, Set<String> theirs) {
        for (String component : components) {
            int slash = component.indexOf('/');
            String pkg = slash > 0 ? component.substring(0, slash) : component;
            if (!pkg.equals(ours) && theirs.contains(pkg)) return pkg;
        }
        return null;
    }
}

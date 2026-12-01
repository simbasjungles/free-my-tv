package io.freemytv;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The folders of All Apps: a name and the packages in it (an app is in one folder at most). Only the lists are
 * worked on here (Prefs.folders reads and saves them), so tests/FoldersTest.java runs it without a TV.
 */
final class Folders {
    private Folders() {}

    /** The longest name: All Apps' title and the menu's rows show it on one line. */
    static final int NAME_MAX = 30;

    static final class Folder {
        String name;
        final List<String> pkgs = new ArrayList<>();

        Folder(String name) {
            this.name = name;
        }
    }

    static Folder find(List<Folder> folders, String name) {
        for (Folder f : folders) if (f.name.equals(name)) return f;
        return null;
    }

    /** The name of the folder the app is in, or null. */
    static String folderOf(List<Folder> folders, String pkg) {
        for (Folder f : folders) if (f.pkgs.contains(pkg)) return f.name;
        return null;
    }

    /** Puts the app in the folder (made, at the end, if it isn't there), out of any other. */
    static void put(List<Folder> folders, String pkg, String name) {
        Folder target = find(folders, name);
        if (target != null && target.pkgs.contains(pkg)) return;   // already there: it keeps its place
        for (Folder f : folders) f.pkgs.remove(pkg);
        if (target == null) {
            target = new Folder(name);
            folders.add(target);
        }
        target.pkgs.add(pkg);
        prune(folders);
    }

    static void take(List<Folder> folders, String pkg) {
        for (Folder f : folders) f.pkgs.remove(pkg);
        prune(folders);
    }

    /** False, and nothing changes, if another folder already has the name. */
    static boolean rename(List<Folder> folders, String from, String to) {
        if (from.equals(to)) return true;
        if (find(folders, to) != null) return false;
        Folder f = find(folders, from);
        if (f != null) f.name = to;
        return true;
    }

    /** The folder goes; its apps are back among the others. */
    static void delete(List<Folder> folders, String name) {
        Folder f = find(folders, name);
        if (f != null) folders.remove(f);
    }

    /** A folder with nothing in it goes away. */
    private static void prune(List<Folder> folders) {
        for (Iterator<Folder> i = folders.iterator(); i.hasNext();) if (i.next().pkgs.isEmpty()) i.remove();
    }
}

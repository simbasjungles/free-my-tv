package io.freemytv;

import java.util.ArrayList;
import java.util.List;

public final class FoldersTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    /** "Games[a, b] Kids[c]": the folders in order, each with its apps in order. */
    private static String show(List<Folders.Folder> folders) {
        StringBuilder sb = new StringBuilder();
        for (Folders.Folder f : folders) sb.append(sb.length() == 0 ? "" : " ").append(f.name).append(f.pkgs);
        return sb.toString();
    }

    private static void is(List<Folders.Folder> folders, String expected) {
        check(show(folders).equals(expected), "expected " + expected + ", got " + show(folders));
    }

    public static void main(String[] args) {
        List<Folders.Folder> f = new ArrayList<>();

        // A new folder is made by its first app, at the end; a second app joins after the first.
        Folders.put(f, "a", "Games");
        Folders.put(f, "b", "Games");
        Folders.put(f, "c", "Kids");
        is(f, "Games[a, b] Kids[c]");
        check("Games".equals(Folders.folderOf(f, "b")), "b is in Games");
        check(Folders.folderOf(f, "z") == null, "z is in no folder");
        check(Folders.find(f, "Kids") != null && Folders.find(f, "kids") == null, "names are matched as typed");

        // An app is in one folder at most: moving it takes it out of the other.
        Folders.put(f, "a", "Kids");
        is(f, "Games[b] Kids[c, a]");
        // Put where it already is: nothing moves.
        Folders.put(f, "c", "Kids");
        is(f, "Games[b] Kids[c, a]");

        // The last app out: the folder goes away, wherever the app went.
        Folders.put(f, "b", "Kids");
        is(f, "Kids[c, a, b]");
        Folders.put(f, "b", "Music");
        Folders.take(f, "b");
        is(f, "Kids[c, a]");
        Folders.take(f, "not-there");
        is(f, "Kids[c, a]");

        // Rename: refused when another folder has the name, and then nothing changes.
        Folders.put(f, "d", "Sports");
        check(!Folders.rename(f, "Sports", "Kids"), "a taken name is refused");
        is(f, "Kids[c, a] Sports[d]");
        check(Folders.rename(f, "Sports", "Sports"), "the same name is fine");
        check(Folders.rename(f, "Sports", "Football"), "a free name is taken");
        is(f, "Kids[c, a] Football[d]");
        check(Folders.rename(f, "Gone", "Anything"), "a folder that's gone changes nothing");
        is(f, "Kids[c, a] Football[d]");

        // Delete: only that folder; its apps are simply in none.
        Folders.delete(f, "Kids");
        is(f, "Football[d]");
        check(Folders.folderOf(f, "a") == null, "a is in no folder after its folder went");
        Folders.delete(f, "Kids");
        is(f, "Football[d]");
        Folders.take(f, "d");
        check(f.isEmpty(), "no folders left");

        System.out.println("Folders: " + assertions + " assertions passed");
    }
}

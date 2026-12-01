package io.freemytv;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * What the manifest may never ship turned on (#578). The manifest is the same on every TV, so:
 *
 * - Nothing on by default is directBootAware. Before the first unlock Android picks the Home among direct-boot-aware
 *   activities only: usually just the system's FallbackHome (priority -1000), which waits for the unlock and hands
 *   over to the default home. A direct-boot-aware home of ours outranks it at every start, in Original mode too, and
 *   App.onCreate reads Prefs, which is closed before the unlock.
 * - Nothing on by default answers COMMON_HOME. CVTE firmware starts its Home as MAIN + HOME + COMMON_HOME, and
 *   Android keeps the default home for MAIN + HOME + DEFAULT, which doesn't cover an intent with one category more.
 *   With ours listed beside the stock launcher, an HQS32NKHM in Original mode started on Free My TV.
 *
 * A boot Home for those boards ships with android:enabled="false" and is turned on by the switch, there only.
 */
public final class ManifestTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String COMMON_HOME = "android.intent.category.COMMON_HOME";
    private static int assertions;

    private static String attr(Element e, String name) {
        return e.getAttributeNS(ANDROID, name);
    }

    /** Anything but a plain "false" may be on: a missing attribute, "true", or a resource (@bool/...). */
    private static boolean mayBeOn(String value) {
        return !"false".equals(value);
    }

    /** Only a missing attribute or a plain "false" is certainly not direct-boot-aware. */
    private static boolean aware(Element e) {
        String value = attr(e, "directBootAware");
        return !value.isEmpty() && !"false".equals(value);
    }

    private static boolean answers(Element component, String category) {
        NodeList categories = component.getElementsByTagName("category");
        for (int i = 0; i < categories.getLength(); i++) {
            if (category.equals(attr((Element) categories.item(i), "name"))) return true;
        }
        return false;
    }

    /** A component's full class name: ".HomeActivity", "HomeActivity" and "io.freemytv.HomeActivity" are the same. */
    private static String full(String pkg, String name) {
        if (name.startsWith(".")) return pkg + name;
        return name.indexOf('.') < 0 ? pkg + "." + name : name;
    }

    static List<String> problems(Document manifest) {
        List<String> problems = new ArrayList<>();
        String pkg = manifest.getDocumentElement().getAttribute("package");
        Element application = (Element) manifest.getElementsByTagName("application").item(0);
        if (application == null) {
            problems.add("no <application>");
            return problems;
        }
        if (aware(application)) problems.add("<application> is directBootAware");
        List<Element> components = new ArrayList<>();
        Map<String, Element> byName = new HashMap<>();
        for (Node n = application.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) continue;
            String tag = n.getNodeName();
            if (!tag.equals("activity") && !tag.equals("activity-alias") && !tag.equals("service")
                    && !tag.equals("receiver") && !tag.equals("provider")) continue;
            components.add((Element) n);
            byName.put(full(pkg, attr((Element) n, "name")), (Element) n);
        }
        for (Element e : components) {
            if (!mayBeOn(attr(e, "enabled"))) continue;
            String name = attr(e, "name");
            // An alias has no directBootAware of its own: it takes its target's.
            Element target = e.getNodeName().equals("activity-alias") ? byName.get(full(pkg, attr(e, "targetActivity"))) : null;
            if (aware(e) || (target != null && aware(target))) {
                problems.add(name + " is directBootAware and on by default");
            }
            if (answers(e, COMMON_HOME)) problems.add(name + " answers COMMON_HOME and is on by default");
        }
        return problems;
    }

    private static Document parse(byte[] xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(new ByteArrayInputStream(xml));
    }

    private static int count(String application) throws Exception {
        String xml = "<manifest package=\"io.freemytv\" xmlns:android=\"" + ANDROID + "\">" + application + "</manifest>";
        return problems(parse(xml.getBytes(StandardCharsets.UTF_8))).size();
    }

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    private static final String HOME = "<intent-filter><action android:name=\"android.intent.action.MAIN\"/>"
            + "<category android:name=\"android.intent.category.HOME\"/>"
            + "<category android:name=\"android.intent.category.DEFAULT\"/></intent-filter>";
    private static final String BOOT = HOME.replace("</intent-filter>", "<category android:name=\"" + COMMON_HOME + "\"/></intent-filter>");

    public static void main(String[] args) throws Exception {
        // The home screen as it is: fine.
        check(count("<application><activity android:name=\".HomeActivity\">" + HOME + "</activity></application>") == 0,
                "a plain home activity is fine");
        check(count("<application><service android:name=\".Screensaver\" android:enabled=\"@bool/dream_in_home\"/></application>") == 0,
                "a component switched by a resource is fine while it isn't direct-boot-aware");
        // #576 as it came: both lines on the home activity, on every TV.
        check(count("<application><activity android:name=\".HomeActivity\" android:directBootAware=\"true\">" + BOOT
                + "</activity></application>") == 2, "a direct-boot-aware home that answers COMMON_HOME: two problems");
        check(count("<application><activity android:name=\".HomeActivity\">" + BOOT + "</activity></application>") == 1,
                "COMMON_HOME alone on the home activity");
        check(count("<application><activity android:name=\".HomeActivity\" android:directBootAware=\"true\">" + HOME
                + "</activity></application>") == 1, "directBootAware alone on the home activity");
        check(count("<application android:directBootAware=\"true\"><activity android:name=\".HomeActivity\">" + HOME
                + "</activity></application>") == 1, "a direct-boot-aware application");
        check(count("<application><receiver android:name=\".HomeReceiver\" android:directBootAware=\"@bool/aware\"/></application>") == 1,
                "a resource may be true");
        // #578's first plan: the category on an alias that ships off, the target still direct-boot-aware.
        check(count("<application><activity android:name=\".HomeActivity\" android:directBootAware=\"true\">" + HOME + "</activity>"
                + "<activity-alias android:name=\".BootHomeAlias\" android:targetActivity=\".HomeActivity\" android:enabled=\"false\">"
                + BOOT + "</activity-alias></application>") == 1, "the alias is off, its target is still direct-boot-aware");
        check(count("<application><activity android:name=\".Boot\" android:directBootAware=\"true\" android:enabled=\"false\"/>"
                + "<activity-alias android:name=\".BootAlias\" android:targetActivity=\".Boot\">" + BOOT
                + "</activity-alias></application>") == 2, "an alias that is on takes its target's directBootAware");
        check(count("<application><activity android:name=\".Boot\" android:directBootAware=\"true\" android:enabled=\"false\"/>"
                + "<activity-alias android:name=\".BootAlias\" android:targetActivity=\"io.freemytv.Boot\"/></application>") == 1,
                "an alias finds its target by its full name too");
        // What can come in: the boot Home as its own activity, shipped off, with the home activity untouched.
        check(count("<application><activity android:name=\".HomeActivity\">" + HOME + "</activity>"
                + "<activity android:name=\".BootHomeActivity\" android:directBootAware=\"true\" android:enabled=\"false\">"
                + BOOT + "</activity></application>") == 0, "a boot Home that ships turned off is fine");

        File file = new File(args.length > 0 ? args[0] : "app/AndroidManifest.xml");
        List<String> found = problems(parse(java.nio.file.Files.readAllBytes(file.toPath())));
        if (!found.isEmpty()) {
            for (String problem : found) System.err.println(file + ": " + problem);
            System.err.println("Android would start it before the first unlock, or as a CVTE board's Home, on every TV and in"
                    + " Original mode too (#578). Ship it with android:enabled=\"false\" and let the switch turn it on.");
            System.exit(1);
        }
        System.out.println("Manifest: " + assertions + " assertions passed");
    }
}

package io.freemytv;

public final class CecTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        // cec_wake: four hex digits with dots, never the TV's own address, never anything a shell could read as more
        check(Cec.address("1.1.0.0") == 0x1100, "1.1.0.0");
        check(Cec.address(" 2.3.0.0 ") == 0x2300, "spaces around it");
        check(Cec.address("a.F.1.2") == 0xAF12, "hex digits");
        check(Cec.address("") == -1 && Cec.address(null) == -1, "unset");
        check(Cec.address("0.0.0.0") == -1, "the TV itself");
        check(Cec.address("1.1.0") == -1 && Cec.address("1.1.0.0.0") == -1 && Cec.address("1.1.0.0.") == -1, "not four parts");
        check(Cec.address("10.1.0.0") == -1 && Cec.address("1..0.0") == -1 && Cec.address("g.1.0.0") == -1, "one digit each");
        check(Cec.address("1.1.0.0'; reboot; '") == -1 && Cec.address("1.1.0.$(id)") == -1, "nothing else gets through");
        check("\\x0f\\x86\\x11\\x00".equals(Cec.streamPath(0x1100)), "<Set Stream Path> to 1.1.0.0");
        check("\\x0f\\x86\\xaf\\x12".equals(Cec.streamPath(0xAF12)), "<Set Stream Path> to a.f.1.2");
        check(Cec.streamPath(-1) == null && Cec.streamPath(0) == null && Cec.streamPath(0x10000) == null, "no frame without an address");
        check(Cec.streamPath(Cec.address("1.1.0.0")).matches("(\\\\x[0-9a-f]{2}){4}"), "only printf escapes reach the shell");
        check("0x1100".equals(Cec.hex(0x1100)) && "0x0200".equals(Cec.hex(0x200)), "as dumpsys writes it");

        // The CEC history of `dumpsys hdmi_control`, as Android writes it
        String history = "[R] time=2026-11-20 02:16:05 message=<Report Audio Status> src: 5, dst: 0, params: 14\n"
                + "[S] time=2026-11-20 02:16:16 message=<User Control Pressed> src: 0, dst: 5, params: 43\n"
                + "[S] time=2026-11-20 02:16:16 message=<User Control Released> src: 0, dst: 5\n"
                + "[S] time=2026-11-20 02:16:20 message=<User Control Pressed> src: 0, dst: 5, params: 41\n"
                + "[R] time=2026-11-20 02:16:21 message=<User Control Pressed> src: 4, dst: 5, params: 43\n"
                + "[S] time=2026-11-20 02:16:23 message=<User Control Pressed> src: 0, dst: 5, params: 43\n"
                + "[R] time=2026-11-20 02:16:24 message=<Report Audio Status> src: 5, dst: 0, params: 94\n";
        check(Cec.audioStatus(history) == 0x94, "the last status wins");
        check(Cec.audioStatus(history) >= 0x80 && (Cec.audioStatus(history) & 0x7F) == 20, "muted, at volume 20");
        check("2026-11-20 02:16:23".equals(Cec.lastTvMute(history)), "the TV's last Mute, not the box's nor a volume key");
        check(Cec.lastTvMute(history).compareTo("2026-11-20 02:16:16") > 0, "times sort as text");
        check(Cec.audioStatus("") == -1 && Cec.lastTvMute("").isEmpty(), "an empty history");
        check(Cec.audioStatus("message=<Report Audio Status> src: 5, dst: 4, params: 94") == -1, "a status for someone else");
        check(Cec.lastTvMute("time=2026-11-20 02:16:21 message=<User Control Pressed> src: 4, dst: 5, params: 43").isEmpty(),
                "another remote's Mute isn't the TV's");

        // The box's line in the TV's CEC list
        String box = "CEC: logical_address: 0x04 device_type: 4 vendor_id: 0 display_name: Xiaomi TV Box power_status: ";
        check(Cec.awake(box + "0 physical_address: 0x1100 port_id: 1"), "on");
        check(Cec.awake(box + "-1 physical_address: 0x1100 port_id: 1"), "just announced, not polled yet");
        check(!Cec.awake(box + "1 physical_address: 0x1100 port_id: 1"), "standby");
        check(!Cec.awake(""), "not listed: asleep behind the soundbar");
        check("Xiaomi TV Box".equals(Cec.name(box + "0 physical_address: 0x1100 port_id: 1")), "its name");
        check(Cec.name("physical_address: 0x1100").isEmpty(), "no name");
        System.out.println("Cec: " + assertions + " assertions passed");
    }
}

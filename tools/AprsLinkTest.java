import com.bubsgarage.pocketpacket.core.*;

import java.util.*;

/** Winlink email by APRS against a made-up Winlink gateway, with lost packets, lost acks and wrong passwords.
 *  java AprsLinkTest     Every call sign, address and password in here is made up. */
public class AprsLinkTest {
    static int fails = 0;

    static void ok(boolean b, String m) {
        System.out.println((b ? "  ok    " : "  FAIL  ") + m);
        if (!b) fails++;
    }

    static final String PASS = "AbC123xyz";

    /** Plays Winlink's side, answering the way the real one does. */
    static class World {
        long now = 1000;
        final List<String> air = new ArrayList<>(), done = new ArrayList<>(), emailed = new ArrayList<>();
        final AprsMessenger m;
        final AprsLink link;
        final Deque<String> replies = new ArrayDeque<>();
        final Set<String> ids = new HashSet<>();
        boolean loggedIn, runFirst, mute, noAcks, noConfirm;
        int loseUp, loseDown, replyNo = 10, challenges;
        String draftTo;
        StringBuilder draft;

        World() {
            m = new AprsMessenger(new AprsMessenger.Io() {
                public void send(String i) { out(i); }
                public long now() { return now; }
                public void changed() { }
            });
            m.setMyCall("N0CALL-7");
            link = new AprsLink(m, new AprsLink.Io() {
                public long now() { return now; }
                public void sent(String mid) { done.add(mid); }
                public void changed() { }
            });
        }

        void out(String info) {
            if (!info.startsWith(":WLNK-1   :")) { air.add(info); return; }
            String t = info.substring(11);
            if (t.startsWith("ack")) return;
            air.add(t);
            if (loseUp > 0) { loseUp--; return; }
            if (mute) return;
            int b = t.lastIndexOf('{');
            String id = t.substring(b + 1);
            if (!noAcks) down("ack" + id);
            if (ids.add(id)) command(t.substring(0, b));
        }

        void down(String t) { replies.add(t); }

        void say(String t) { down(t + "{" + replyNo++); }

        void command(String t) {
            if (!loggedIn) {
                if (challenges > 0 && t.length() == 6) {
                    if (t.contains("1") && t.contains("b") && t.contains("2")) {
                        loggedIn = true;
                        say("Hello N0CALL-7. Login valid for ~2 hours");
                        if (runFirst) say("New message to: pat@example.com. Send /EX when complete.");
                    } else say("Invalid login challenge response -- 2 attempts remaining");
                    return;
                }
                challenges++;
                say("Login [425]:");
                return;
            }
            if (t.startsWith("SP ")) {
                draftTo = t.split(" ")[1];
                draft = new StringBuilder(t.split(" ", 3)[2]).append("\n");
                say("New message to: " + draftTo + ". Send /EX when complete.");
            } else if (t.equals("/EX") && draft != null) {
                emailed.add(draftTo + "|" + draft);
                draft = null;
                if (!noConfirm) say("Message sent to: " + draftTo);
            } else if (draft != null) draft.append(t).append("\n");
            else if (t.equals("L")) {
                say("1) Net tonight 2043 bytes");
                say("2) Position Report 504 bytes");
            } else if (t.matches("R\\d")) {
                say("Net tonight Fm:N0TEST Msg:The net starts at 7");
                say("on 145.050. 73");
            } else say("SP, SMS, L, R#, K#, Y#, F#, P, G, A, I, PR, B (? + cmd for more)");
        }

        void run(int seconds) {
            for (int i = 0; i < seconds; i++) {
                now += 1000;
                if (i % 3 == 0 && !replies.isEmpty()) {
                    String r = replies.poll();
                    if (loseDown > 0) loseDown--;
                    else m.onReport(Aprs.parseTnc2("N0GATE>APRS:}WLNK-1>APWL2K,TCPIP,N0GATE*::N0CALL-7 :" + r));
                }
                m.tick();
                link.tick();
            }
        }

        String texts() {
            StringBuilder b = new StringBuilder();
            for (String s : air) if (s.contains("{")) b.append(s, 0, s.lastIndexOf('{')).append(" | ");
            return b.toString();
        }
    }

    static WlMessage msg(String to, String subject, String body) {
        return WlMessage.create("N0CALL", Arrays.asList(to.split(",")), null, subject, body, 1700000000000L);
    }

    static String probs(WlMessage m) {
        return String.join(" ", AprsLink.plan(m).problems);
    }

    public static void main(String[] a) {
        WlMessage hi = msg("pat@example.com", "Camp", "We made it.\n\nAll well here.");
        System.out.println("Working out the packets:");
        ok(AprsLink.plan(hi).packets.equals(List.of("SP pat@example.com Camp", "We made it.", "All well here.", "/EX")), "" + AprsLink.plan(hi).packets);
        AprsLink.Plan p = AprsLink.plan(msg("N0TEST", "Long", "word ".repeat(40)));
        boolean fit = true;
        for (String s : p.packets) fit &= s.length() <= 67 && Aprs.messageInfo("WLNK-1", s, "1").equals(":WLNK-1   :" + s + "{1");
        ok(fit && p.packets.size() == 6, "long text split at spaces, every packet fits: " + p.packets.size());
        ok(probs(msg("a@example.com,b@example.com", "x", "y")).contains("2 addresses"), "two addresses refused");
        WlMessage att = msg("N0TEST", "x", "y");
        att.addFile("a.txt", new byte[]{1});
        ok(probs(att).contains("attachment"), "attachment refused");
        ok(probs(msg("N0TEST", "x", "word ".repeat(200))).contains("too long"), "too long refused: " + probs(msg("N0TEST", "x", "word ".repeat(200))));
        ok(probs(msg("pat@example.com", "s".repeat(60), "y")).contains("too long together"), "long subject refused");
        ok(probs(msg("N0TEST", "x", " \n ")).contains("no text"), "empty refused");
        p = AprsLink.plan(msg("N0TEST", "Caf\u00e9 {1}", "P\n/ex\nack12\nS\u00ed ~ 5|6"));
        ok(p.changed && p.packets.equals(List.of("SP N0TEST Cafe (1)", "\"P\"", "\"/ex\"", "\"ack12\"", "Si - 5/6", "/EX")), "commands and odd characters made safe: " + p.packets);
        ok(!AprsLink.plan(hi).changed, "ordinary text isn't changed");

        System.out.println("Sending:");
        World w = new World();
        ok(w.link.send(AprsLink.plan(hi), "MID1", PASS) == null && w.link.busy(), "starts");
        ok(w.air.size() == 1, "one packet at a time");
        w.run(120);
        ok(w.link.state() == AprsLink.State.DONE && w.done.equals(List.of("MID1")), "sent and confirmed: " + w.link.note());
        ok(w.emailed.equals(List.of("pat@example.com|Camp\nWe made it.\nAll well here.\n")), "what Winlink got: " + w.emailed);
        ok(!w.texts().contains(PASS), "the password never went out: " + w.texts());
        int before = w.air.size();
        w.link.send(AprsLink.plan(hi), "MID2", PASS);
        w.run(120);
        ok(w.done.size() == 2 && w.air.size() - before == 4, "a second one within two hours needs no login: " + (w.air.size() - before) + " packets");

        w = new World();
        w.runFirst = true;
        w.link.send(AprsLink.plan(hi), "M", PASS);
        w.run(200);
        ok(w.emailed.size() == 1 && w.emailed.get(0).equals("pat@example.com|Camp\nWe made it.\nAll well here.\n") && w.done.size() == 1, "same result if Winlink also runs the command from before the login");

        int through = 0;
        for (int k = 1; k <= 40; k++) {
            World x = new World();
            Random r = new Random(k);
            x.link.send(AprsLink.plan(hi), "M", PASS);
            for (int i = 0; i < 60 && x.link.busy(); i++) {
                if (r.nextInt(3) == 0) x.loseUp = 1;
                if (r.nextInt(3) == 0 && !x.replies.isEmpty() && x.replies.peek().startsWith("ack")) x.loseDown = 1;
                x.run(40);
            }
            if (x.link.state() == AprsLink.State.DONE && !(x.emailed.size() == 1 && x.emailed.get(0).endsWith("Camp\nWe made it.\nAll well here.\n"))) ok(false, "lossy run " + k + ": " + x.emailed);
            if (x.link.state() != AprsLink.State.DONE && !x.done.isEmpty()) ok(false, "lossy run " + k + " marked sent without a confirmation");
            if (x.link.state() == AprsLink.State.DONE) through++;
            if (k == 40) ok(through > 10, "40 runs with lost packets and acks: text in order, once, and never marked sent without a confirmation (" + through + " got through)");
        }

        System.out.println("When it goes wrong:");
        w = new World();
        w.link.send(AprsLink.plan(hi), "M", "wrongpass9");
        w.run(300);
        ok(w.link.state() == AprsLink.State.FAILED && w.link.note().contains("2 attempts remaining") && w.challenges == 1, "wrong password: one try, then stop");
        w = new World();
        w.link.send(AprsLink.plan(hi), "M", "Ab1");
        w.run(60);
        ok(w.link.state() == AprsLink.State.FAILED && w.air.size() == 1, "password too short for the question: nothing sent. " + w.link.note());
        w = new World();
        w.mute = true;
        w.link.send(AprsLink.plan(hi), "M", PASS);
        w.run(900);
        ok(w.link.state() == AprsLink.State.FAILED && w.link.note().startsWith("No ack") && w.air.size() == 5, "nobody hears us: 5 tries, then stop");
        w = new World();
        w.loggedIn = w.noConfirm = true;
        w.link.send(AprsLink.plan(hi), "M", PASS);
        w.run(900);
        ok(w.link.state() == AprsLink.State.UNCONFIRMED && w.done.isEmpty(), "no confirmation: not marked sent");
        w.say("Message sent to: other@example.com");
        w.run(10);
        ok(w.done.isEmpty(), "a confirmation for someone else doesn't count");
        w.say("Message sent to: SMTP:Pat@example.com");
        w.run(10);
        ok(w.done.equals(List.of("M")) && w.link.state() == AprsLink.State.DONE, "a late one does");
        w = new World();
        w.loggedIn = true;
        w.link.send(AprsLink.plan(hi), "M", PASS);
        w.run(5);
        w.say("Message sent to: pat@example.com");
        w.run(4);
        ok(w.done.isEmpty(), "\"Message sent\" before the end is ignored");
        w = new World();
        w.noAcks = true;
        w.loggedIn = true;
        w.link.send(AprsLink.plan(hi), "M", PASS);
        w.run(20);
        ok(w.texts().contains("We made it."), "an answer counts as an ack");
        int n = w.air.size();
        w.link.stop();
        w.run(600);
        ok(w.air.size() == n && w.link.state() == AprsLink.State.STOPPED && w.done.isEmpty(), "stop: nothing more goes out");
        ok(w.link.draftOpen() && w.link.list(PASS) != null, "no mail check while Winlink has the unfinished message open");
        w.noAcks = false;
        w.link.send(AprsLink.plan(hi), "M", PASS);
        w.run(120);
        ok(w.emailed.equals(List.of("pat@example.com|Camp\nWe made it.\nAll well here.\n")), "sending again starts the message over");

        System.out.println("The login:");
        w = new World();
        w.link.send(AprsLink.plan(hi), "M", PASS);
        for (int i = 0; i < 9; i++) w.say("Login [" + (i + 1) + "23]:");
        w.run(20);
        int answers = 0;
        for (String s : w.air) if (s.matches("\\S{6}\\{\\d+")) answers++;
        ok(answers <= 1, "fake login questions get one answer at most: " + answers);
        w = new World();
        w.say("Login [425]:");
        w.run(30);
        ok(w.air.isEmpty(), "and none when you haven't asked for anything");

        System.out.println("Reading mail:");
        w = new World();
        w.link.list(PASS);
        w.run(200);
        ok(w.link.state() == AprsLink.State.DONE && w.link.waiting().size() == 2 && w.link.waiting().get(0).text.equals("Net tonight 2043 bytes"), "list");
        w.link.read(1, PASS);
        w.run(200);
        ok(String.join(" ", w.link.reading()).equals("Net tonight Fm:N0TEST Msg:The net starts at 7 on 145.050. 73"), "message: " + w.link.reading());
        w = new World();
        w.loggedIn = true;
        w.say("You have 2 Winlink mail messages pending");
        w.link.list(PASS);
        w.run(200);
        ok(w.link.waiting().size() == 2 && w.link.listNote().isEmpty(), "the daily notice isn't taken for the list");
        System.out.println(fails == 0 ? "AprsLinkTest: all passed" : "AprsLinkTest: " + fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}

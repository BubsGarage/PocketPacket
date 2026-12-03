import com.bubsgarage.pocketpacket.core.*;
import java.util.*;
public class SessionTest { 
  static int f=0; static void ck(String n, boolean ok, Object d){ System.out.printf("  %-46s %s %s%n", n, ok?"ok":"FAIL", ok?"":d); if(!ok)f++; }
  public static void main(String[] a){
    TermSession s=new TermSession();
    s.addRx("Welcome to MYNODE\r\nType ?\rde MYNODE>");
    ck("lines split on CR / CRLF", s.view(40,100).size()==3, s.view(40,100).size());
    ck("prompt waits in partial line", s.partial().equals("de MYNODE>"), s.partial());
    s.add("BBS", TermSession.Kind.TX);
    List<TermSession.Line> v=s.view(40,100);
    ck("answer goes on the prompt's line", v.get(2).text.equals("de MYNODE> BBS") && v.get(2).kind==TermSession.Kind.TX, v.get(2).text);
    s.addRx("Hello\u001b[1;32m green\u001b[0m\tthere\r");
    v=s.view(40,100);
    ck("ANSI codes stripped, tabs expanded", v.get(3).text.equals("Hello green    there"), v.get(3).text);
    s.addRx("partial line");
    s.add("*** Disconnected", TermSession.Kind.SYS);
    v=s.view(40,100);
    ck("message goes below a half-finished line", v.get(4).text.equals("partial line") && v.get(5).text.equals("*** Disconnected"), v.get(4).text+"|"+v.get(5).text);
    s.clear();
    String longLine="  "+"word ".repeat(30).trim();
    s.addRx(longLine+"\r");
    v=s.view(40,100);
    boolean fits=true; for (TermSession.Line l: v) fits&=l.text.length()<=40;
    ck("long line wraps within 40 columns", fits && v.size()==5, v.size());
    ck("continuations indented 4 (lead 2 + 2)", v.get(1).text.startsWith("    word"), "["+v.get(1).text+"]");
    s.clear(); s.addRx("x".repeat(95)+"\r"); v=s.view(40,100);
    fits=true; int tot=0; for (TermSession.Line l: v){ fits&=l.text.length()<=40; tot+=l.text.trim().length(); }
    ck("a 95-char word breaks, nothing lost", fits && tot==95, v.size()+" lines, "+tot+" chars");
    ck("parse 'N0TEST-7 via MYNODE,K6ABC # Hilltop'", ok(TermSession.parseTarget("N0TEST-7 via MYNODE,K6ABC # Hilltop"),"N0TEST-7","MYNODE,K6ABC","Hilltop"), "");
    ck("'c MYNODE' -> connect MYNODE", ok(TermSession.connectRequest("c MYNODE"),"MYNODE","",""), "");
    ck("'C mynode v n0test-1' -> via N0TEST-1", ok(TermSession.connectRequest("C mynode v n0test-1"),"MYNODE","N0TEST-1",""), "");
    ck("'/connect N0CALL-10' works", ok(TermSession.connectRequest("/connect N0CALL-10"),"N0CALL-10","",""), "");
    ck("bare 'MYNODE' connects", ok(TermSession.connectRequest("MYNODE"),"MYNODE","",""), "");
    ck("'hello there friend' is not a connect", TermSession.connectRequest("hello there friend")==null, "");
    ck("'N0TEST-7 via MYNODE' (no c) connects", ok(TermSession.connectRequest("N0TEST-7 via MYNODE"),"N0TEST-7","MYNODE",""), "");
    ck("saved stations list parses", TermSession.parseStations("# my list\nMYNODE  # home node\n\nN0TEST-7 via MYNODE # Hilltop\nbad line!!\n").size()==2, "");
    // ---- node tracker, fed the real lines from the field test
    NodeTracker nt=new NodeTracker(); nt.reset("MYNODE");
    ck("starts at the station you connected to", nt.current().equals("MYNODE"), nt.current());
    nt.onTyped("c 1 nodeb"); nt.onLine("MYNODE:N0CALL-9} Connected to NODEB");
    ck("BPQ 'Connected to NODEB' -> NODEB", nt.current().equals("NODEB"), nt.current());
    nt.onTyped("c nodec"); nt.onLine("NODEB:W6JBR-7} Attempting downlink to NODEC");
    ck("'Attempting downlink' doesn't move it", nt.current().equals("NODEB"), nt.current());
    nt.onLine("NODEB:W6JBR-7} Connected to NODEC");
    nt.onLine("###CONNECTED TO WILD NODE NODEC-7(AA6DP) CHANNEL A");
    ck("KA-Node '###CONNECTED TO WILD NODE NODEC-7' -> NODEC-7", nt.current().equals("NODEC-7"), nt.current());
    nt.onTyped("c noded"); nt.onLine("###LINK MADE");
    ck("'###LINK MADE' -> the node you typed (NODED)", nt.current().equals("NODED"), nt.current());
    nt.onLine("NODED:N0NODE-8} ?=Commands, I=Info, BBS=Mail, T=Chat, U=Users, D=Weather");
    nt.onTyped("c farbbs"); nt.onLine("NODED:N0NODE-8} Connected to FARBBS:N0BBS-5");
    ck("'Connected to FARBBS:N0BBS-5' -> FARBBS", nt.current().equals("FARBBS"), nt.current());
    nt.onTyped("bbs"); nt.onLine("FARBBS:N0BBS-5} Connected to N0BBS-1");
    ck("BBS 'Connected to N0BBS-1' -> N0BBS-1", nt.current().equals("N0BBS-1"), nt.current());
    nt.onLine("NODEB:W6JBR-7} Failure with NODEC");
    ck("'ALIAS:CALL} Failure with' -> that node is talking", nt.current().equals("NODEB"), nt.current());

    // ---- script runner: route through simulated nodes
    final List<String> sent=new ArrayList<>(); final List<String> prog=new ArrayList<>(); final long[] clock={0}; final boolean[] res={false,false};
    ScriptRunner sr=new ScriptRunner(new ScriptRunner.Io(){
      public void sendLine(String l){ sent.add(l); }
      public long now(){ return clock[0]; }
      public void progress(String m, boolean e){ prog.add((e?"ERR ":"")+m); }
      public void finished(boolean ok){ res[0]=true; res[1]=ok; }});
    List<String> r=ScriptRunner.parseRoute("FARBBS BBS: MYNODE > c 1 nodeb s > c nodec s > c noded s > c farbbs s > bbs");
    ck("route parses: name + first station + 5 hops", r!=null && r.size()==7 && r.get(0).equals("FARBBS BBS") && r.get(1).equals("MYNODE"), r);
    sr.start("FARBBS BBS", ScriptRunner.routeSteps(r.subList(2, r.size())));
    ck("sends the first hop", sent.size()==1 && sent.get(0).equals("c 1 nodeb s"), sent);
    sr.onRx("MYNODE:N0CALL-9} Connected to NODEB\r");
    ck("waits for 'Connected to', then next hop", sent.size()==2 && sent.get(1).equals("c nodec s"), sent);
    sr.onRx("NODEB:W6JBR-7} Attempting downlink to NODEC\r");
    ck("'Attempting downlink' is not success", sent.size()==2, sent);
    sr.onRx("NODEB:W6JBR-7} Connected to NODEC\r###CONNECTED TO WILD NODE NODEC-7(AA6DP) CHANNEL A\r");
    sr.onRx("###LINK MADE\r");
    ck("KA-Node '###LINK MADE' counts", sent.size()==4 && sent.get(3).equals("c farbbs s"), sent);
    sr.onRx("NODED:N0NODE-8} Connected to FARBBS:N0BBS-5\r");
    ck("last step sent, route done", sent.size()==5 && sent.get(4).equals("bbs") && res[0] && res[1], sent+" "+prog);
    // failure
    sent.clear(); res[0]=false;
    sr.start("TEST", ScriptRunner.routeSteps(java.util.Arrays.asList("c 1 nodeb s","c nodec s","bbs")));
    sr.onRx("MYNODE:N0CALL-9} Connected to NODEB\r");
    sr.onRx("NODEB:W6JBR-7} Failure with NODEC\r");
    ck("'Failure with NODEC' stops the route", res[0] && !res[1] && sent.size()==2, prog.get(prog.size()-1));
    // timeout
    sent.clear(); res[0]=false;
    sr.start("TEST", ScriptRunner.routeSteps(java.util.Arrays.asList("c 1 nodeb s","bbs")));
    clock[0]+=181_000; sr.tick();
    ck("no answer for 3 minutes stops the route", res[0] && !res[1], prog.get(prog.size()-1));
    // BBS message, KPC style: SUBJECT: prompt arrives without a line end
    sent.clear(); res[0]=false; clock[0]=0;
    sr.start("Message", ScriptRunner.messageSteps("S","n0bbs","Greetings from PocketPacket!","Hello from my phone.\n73 de N0CALL"));
    ck("sends 'S N0BBS'", sent.size()==1 && sent.get(0).equals("S N0BBS"), sent);
    sr.onRx("255898 BYTES AVAILABLE\rSUBJECT: ");
    ck("answers the SUBJECT: prompt", sent.size()==2 && sent.get(1).equals("Greetings from PocketPacket!"), sent);
    sr.onRx("ENTER MESSAGE--END WITH CTRL-Z OR /EX ON A SINGLE LINE\r");
    ck("sends body lines then /EX", sent.size()==5 && sent.get(4).equals("/EX"), sent);
    sr.onRx("MESSAGE SAVED\r");
    ck("message done", res[0] && res[1], prog);
    // BBS that asks differently: carries on after the wait
    sent.clear(); res[0]=false; clock[0]=0;
    sr.start("Message", ScriptRunner.messageSteps("SP","w6abc","Hi","Test"));
    clock[0]+=31_000; sr.tick();
    ck("no subject prompt seen: carries on after 30 s", sent.size()==2 && sent.get(1).equals("Hi"), sent);
    System.out.println(f==0?"ALL PASSED":f+" FAILED");
  }
  static boolean ok(TermSession.Target t,String c,String v,String n){ return t!=null && t.call.equals(c) && String.join(",",t.via).equals(v) && t.note.equals(n); }
}

import com.bubsgarage.pocketpacket.core.*;
import java.util.*;
/** The packet-mode HEARD list: direct vs via, node/RMS/digi, time window, save/load.   java HeardTest */
public class HeardTest {
  static int fails=0;
  static void ok(boolean b,String m){ if(!b){fails++;System.out.println("FAIL "+m);} }
  static Ax25Frame f(String src,String[] digis,boolean[] rep,int pid,String info,boolean ui){
    byte[] b=Ax25Frame.encode(ui?"BEACON":"KO6GVH-7",src,digis,true,ui?0x03:0x00,pid,info==null?null:info.getBytes());
    for(int i=0;digis!=null&&i<digis.length;i++) if(rep[i]) b[14+7*i+6]|=0x80;
    return Ax25Frame.parse(b);
  }
  public static void main(String[] a){
    HeardList h=new HeardList(); long t=1_000_000_000L;
    // NODES broadcast from KO6GVH-9 alias SNMRCS
    byte[] nodes=new byte[7]; nodes[0]=(byte)0xFF; byte[] al="SNMRCS".getBytes(); System.arraycopy(al,0,nodes,1,6);
    byte[] nb=Ax25Frame.encode("NODES","KO6GVH-9",null,true,0x03,0xCF,nodes);
    h.heard(Ax25Frame.parse(nb),t);
    h.heard(f("KO6GVH-12",null,null,0xF0,"WINLINK RMS GATEWAY",true),t+1000);
    h.heard(f("N0CALL-7",new String[]{"W6JBR-7","WIDE2-1"},new boolean[]{true,false},0xF0,"hello",true),t+2000);
    h.heard(f("KO6GVH-9",null,null,0xF0,"[SNMRCS] NODE / BBS / CHAT",true),t+3000);
    h.heard(f("KO6GVH-7",null,null,0xF0,"me",true),t+3500);
    Set<String> hide=new HashSet<>(Collections.singleton("KO6GVH-7"));
    List<HeardList.Station> l=h.list(3600_000L,t+4000,hide);
    for(HeardList.Station s:l) System.out.println(s.call+" | "+s.what()+" | "+(s.direct?"direct":"via "+s.via)+" | "+s.count+" | conn:"+s.pathForConnect());
    ok(l.size()==4,"4 stations (own hidden)");
    ok(h.find("W6JBR-7").count==1,"digi counted");
    ok(h.find("KO6GVH-9").what().equals("SNMRCS node"),"node alias");
    ok(h.find("KO6GVH-12").kind.equals("RMS"),"rms");
    ok(!h.find("N0CALL-7").direct && h.find("N0CALL-7").via.equals("W6JBR-7"),"via digi");
    ok(h.find("W6JBR-7").direct && h.find("W6JBR-7").kind.equals("digi"),"digi direct");
    ok(h.find("KO6GVH-9").count==2,"count");
    ok(h.list(60_000L,t+3_700_000L,null).size()==0,"window");
    String saved=h.save(t+4000); HeardList h2=new HeardList(); h2.load(saved,t+5000);
    ok(h2.size()==5 && h2.find("KO6GVH-9").alias.equals("SNMRCS"),"save/load");
    h2.load(saved,t+25L*3600_000L); ok(h2.size()==0,"expire 24h");
    ok(HeardList.parseWindow("15m")==900_000L && HeardList.parseWindow("6h")==21_600_000L && HeardList.parseWindow("all")==0 && HeardList.parseWindow("x")==-1,"parse");
    System.out.println(fails==0?"ALL OK":"FAILURES "+fails);
  }
}

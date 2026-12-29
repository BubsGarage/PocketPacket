import com.bubsgarage.pocketpacket.core.GatewayList;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Makes the gateway list the app carries.
 *   java -cp build MakeGateways                          downloads the list Pat publishes
 *   java -cp build MakeGateways gateway_status.json.gz   uses a copy you already have
 */
public class MakeGateways {
    public static void main(String[] a) throws Exception {
        Path out = Paths.get("app/src/main/assets/gateways.txt");
        GatewayList l = a.length > 0 ? GatewayList.fromGzip(Files.readAllBytes(Paths.get(a[0])))
                : GatewayList.download("PocketPacket-tools");
        Files.createDirectories(out.getParent());
        Files.write(out, l.save().getBytes(StandardCharsets.UTF_8));
        System.out.println(out + ": " + l.gateways.size() + " channels, list dated "
                + java.time.Instant.ofEpochSecond(l.dateSec));
    }
}

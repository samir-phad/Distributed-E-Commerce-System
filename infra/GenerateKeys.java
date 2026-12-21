import java.nio.file.*;
import java.security.*;

class GenerateKeys {
    public static void main(String[] args) throws Exception {
        Path privateKey = Path.of("/private/private.der");
        Path publicKey = Path.of("/keys/public.der");
        if (Files.exists(privateKey) && Files.exists(publicKey)) return;
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var keys = generator.generateKeyPair();
        Files.write(privateKey, keys.getPrivate().getEncoded());
        Files.write(publicKey, keys.getPublic().getEncoded());
    }
}

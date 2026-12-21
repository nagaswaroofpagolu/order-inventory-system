package portfolio.stockpilot;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.time.Instant;

/** Session-only demo authentication. Random credentials are printed locally.
 * Nothing is embedded in the repository or stored in the database.
 */
public final class Auth {
    public record Session(String role,long expires) {}
    private final SecureRandom random=new SecureRandom();
    private record Credential(byte[] salt,byte[] hash) {}
    private final Map<String,Credential> credentials=new HashMap<>();
    private final Map<String,Session> sessions=new HashMap<>();
    private final Deque<Long> failed=new ArrayDeque<>();
    private static final long TTL=1800;
    public Auth(){
        setup("admin","STOCKPILOT_ADMIN_PASSWORD");
        setup("staff","STOCKPILOT_STAFF_PASSWORD");
    }
    private static byte[] digest(String p,byte[] salt){
        try{return javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new javax.crypto.spec.PBEKeySpec(p.toCharArray(),salt,120000,256)).getEncoded();}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }
    private String token(){byte[] b=new byte[24];random.nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    private void setup(String role,String env){
        String p=System.getenv(env);
        if(p==null||p.isBlank()){
            p=token().substring(0,16);
            System.out.println(role+" demo password: "+p);
        }
        byte[] salt=new byte[16];random.nextBytes(salt);credentials.put(role,new Credential(salt,digest(p,salt)));
    }
    private long now(){return Instant.now().getEpochSecond();}
    private void cleanup(){long n=now();sessions.values().removeIf(s->s.expires()<=n);while(!failed.isEmpty()&&failed.peekFirst()<n-60)failed.removeFirst();}
    public synchronized String login(String user,String password){
        cleanup();if(failed.size()>=12)throw new IllegalStateException("Too many failed attempts. Try again in one minute.");
        if(user==null||password==null||password.length()>200||!credentials.containsKey(user)||!MessageDigest.isEqual(credentials.get(user).hash(),digest(password,credentials.get(user).salt()))){
            failed.addLast(now());return null;
        }
        String token=token();sessions.put(token,new Session(user,now()+TTL));return token;
    }
    public synchronized Session get(String token){cleanup();return token==null?null:sessions.get(token);}
    public synchronized void logout(String token){if(token!=null)sessions.remove(token);}
}

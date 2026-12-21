import javax.tools.ToolProvider;
public class Compile {
    public static void main(String[] args) throws Exception {
        java.nio.file.Files.createDirectories(java.nio.file.Path.of("out"));
        var compiler=ToolProvider.getSystemJavaCompiler();
        if(compiler==null)throw new IllegalStateException("Install a JDK 17+ (compiler required).");
        int status=compiler.run(null,System.out,System.err,"-encoding","UTF-8","-d","out","src/Inventory.java","src/Auth.java","src/Main.java","src/InventoryTest.java");
        if(status!=0)System.exit(status);
    }
}

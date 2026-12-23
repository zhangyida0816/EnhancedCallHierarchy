import com.intellij.ide.plugins.PluginDescriptorLoader;
import com.intellij.ide.plugins.PluginInstaller;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.util.BuildNumber;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

/** Runs only in the SDK-only JVM. The installer receives a fresh, empty directory. */
public final class DistributionCheck extends LightJavaCodeInsightFixtureTestCase {
    public void testReadAndUnpackUsingTargetIde() throws Exception {
        Path archive = Path.of(System.getProperty("hierarchy.archive")).toRealPath();
        Path dest = Path.of(System.getProperty("hierarchy.unpack")).toAbsolutePath().normalize();
        String root = "EnhancedCallHierarchy";
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            List<String> entries = zip.stream().map(e -> e.getName()).toList();
            assertEquals(1, entries.stream().filter(n -> n.endsWith(".jar")).count());
            for (String name : entries) {
                assertTrue(name, name.equals(root + "/") || name.equals(root + "/lib/")
                        || name.matches("EnhancedCallHierarchy/lib/EnhancedCallHierarchy-[0-9A-Za-z_.-]+[.]jar"));
            }
        }
        BuildNumber target = BuildNumber.fromString("IC-242.21829.142");
        assertNotNull(target);
        var descriptor = PluginDescriptorLoader.loadDescriptorFromArtifact(archive, target);
        assertNotNull(descriptor);
        assertEquals("local.enhanced.call.hierarchy", descriptor.getPluginId().getIdString());
        assertFalse(PluginManagerCore.isIncompatible(descriptor, target));
        assertEquals("242", descriptor.getSinceBuild());
        assertEquals("242.*", descriptor.getUntilBuild());
        assertEquals(root, PluginInstaller.rootEntryName(archive));
        Files.createDirectory(dest);
        Path extracted = PluginInstaller.unpackPlugin(archive, dest);
        assertEquals(dest.resolve(root), extracted);
        Path jar = extracted.resolve("lib").resolve(root + "-" + descriptor.getVersion() + ".jar");
        assertTrue(Files.isRegularFile(jar));
        System.out.println("IDE installer verified " + descriptor.getPluginId() + " " + descriptor.getVersion()
                + " on " + target + " unpacked " + Files.size(jar) + " bytes");
    }
}

package org.example.spotifymixer.patcher;

import org.junit.*;
import static org.junit.Assert.*;
import java.io.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.*;
import org.jf.dexlib2.*;
import org.jf.dexlib2.dexbacked.*;
import org.jf.dexlib2.iface.*;
import org.jf.dexlib2.iface.instruction.*;
import org.jf.dexlib2.iface.reference.*;
import org.jf.dexlib2.immutable.*;
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction10x;
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction11n;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;

public class PatchEngineTest {
    @Test public void rejectsUnsignedOrMalformedInput() throws Exception {
        File input=File.createTempFile("invalid",".apk"),out=File.createTempFile("output",".apk");out.delete();
        try {PatchEngine.patch(input,new byte[0],out);fail("Unexpected acceptance");}
        catch(Exception expected){assertFalse(out.exists());}
        finally{input.delete();out.delete();}
    }
    @Test public void findsActivityInLaterDexAndAppendsPayload() throws Exception {
        File input = File.createTempFile("fixture", ".apk");
        File output = File.createTempFile("patched", ".apk");
        byte[] payload = java.nio.file.Files.readAllBytes(new File("build/generated/payloadAssets/mixer.dex").toPath());
        try {
            byte[] primary = fixtureDex("Lfixture/Other;");
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(input))) {
                PatchEngine.write(zip, "AndroidManifest.xml", new byte[]{1}, false);
                PatchEngine.write(zip, "classes.dex", primary, false);
                PatchEngine.write(zip, "classes2.dex", fixtureDex("Lfixture/Second;"), false);
                PatchEngine.write(zip, "classes3.dex", fixtureDex(PatchEngine.TARGET), false);
            }
            PatchEngine.rewrite(input, payload, output);
            try (ZipFile zip = new ZipFile(output)) {
                assertArrayEquals(primary, PatchEngine.read(zip.getInputStream(zip.getEntry("classes.dex"))));
                assertArrayEquals(payload, PatchEngine.read(zip.getInputStream(zip.getEntry("classes4.dex"))));
                DexBackedDexFile patched = new DexBackedDexFile(null,
                    PatchEngine.read(zip.getInputStream(zip.getEntry("classes3.dex"))));
                Method hook = patched.getClasses().iterator().next().getMethods().iterator().next();
                Iterator<? extends Instruction> code = hook.getImplementation().getInstructions().iterator();
                ReferenceInstruction invoke = (ReferenceInstruction) code.next();
                assertEquals(PatchEngine.PAYLOAD, ((MethodReference) invoke.getReference()).getDefiningClass());
                assertEquals(0, ((RegisterRangeInstruction) invoke).getStartRegister());
                assertEquals(Opcode.CONST_4, code.next().getOpcode());
                assertEquals(Opcode.RETURN_VOID, code.next().getOpcode());
                assertFalse(code.hasNext());
            }
        } finally {
            input.delete();
            output.delete();
        }
    }

    private static byte[] fixtureDex(String type) throws IOException {
        ImmutableMethodImplementation code = new ImmutableMethodImplementation(1,
            Arrays.asList(new ImmutableInstruction11n(Opcode.CONST_4, 0, 1),
                new ImmutableInstruction10x(Opcode.RETURN_VOID)),
            Collections.emptyList(), Collections.emptyList());
        ImmutableMethod method = new ImmutableMethod(type, "onResume", Collections.emptyList(),
            "V", AccessFlags.PROTECTED.getValue(), Collections.emptySet(), Collections.emptySet(), code);
        ImmutableClassDef cls = new ImmutableClassDef(type, AccessFlags.PUBLIC.getValue(),
            "Landroid/app/Activity;", Collections.emptyList(), null, Collections.emptySet(),
            Collections.emptyList(), Collections.singletonList(method));
        DexPool pool = new DexPool(Opcodes.forApi(24));
        pool.internClass(cls);
        MemoryDataStore store = new MemoryDataStore();
        pool.writeTo(store);
        return store.getData();
    }

    @Test public void bundledPayloadContainsMenu() throws Exception {
        byte[] payload=java.nio.file.Files.readAllBytes(new File("build/generated/payloadAssets/mixer.dex").toPath());
        DexBackedDexFile dex=new DexBackedDexFile(Opcodes.forApi(24),payload);
        boolean found=false;
        for(ClassDef c:dex.getClasses())if(c.getType().equals(PatchEngine.PAYLOAD)) {
            for(Method m:c.getMethods())if(m.getName().equals("attach") && m.getParameterTypes().toString().equals("[Landroid/app/Activity;]"))found=true;
        }
        assertTrue("Bundled DEX must define MixerMenu.attach(Activity)",found);
    }
    @Test public void realApkRoundTrip() throws Exception {
        String source=System.getenv("MIXER_TEST_APK");Assume.assumeNotNull(source);
        File input=new File(source);
        byte[] payload=java.nio.file.Files.readAllBytes(new File("build/generated/payloadAssets/mixer.dex").toPath());
        File dir=new File(System.getenv("MIXER_TEST_OUTPUT"));dir.mkdirs();
        File unsigned=new File(dir,"unsigned.apk"),signed=new File(dir,"signed.apk");
        PatchEngine.patch(input,payload,unsigned);
        try(ZipFile before=new ZipFile(input);ZipFile after=new ZipFile(unsigned)) {
            assertNotNull(after.getEntry("classes18.dex"));
            assertArrayEquals(PatchEngine.read(before.getInputStream(before.getEntry("AndroidManifest.xml"))),PatchEngine.read(after.getInputStream(after.getEntry("AndroidManifest.xml"))));
            for(Enumeration<? extends ZipEntry> e=before.entries();e.hasMoreElements();) {
                ZipEntry entry=e.nextElement();String name=entry.getName();
                if(entry.isDirectory()||PatchEngine.isSignature(name)||name.equals("stamp-cert-sha256")||name.equals("classes2.dex"))continue;
                assertNotNull(name,after.getEntry(name));
                assertEquals(name,entry.getCrc(),after.getEntry(name).getCrc());
            }
            DexBackedDexFile dex=new DexBackedDexFile(Opcodes.forApi(24),PatchEngine.read(after.getInputStream(after.getEntry("classes2.dex"))));
            int hooks=0;for(ClassDef c:dex.getClasses())for(Method m:c.getMethods())if(c.getType().equals(PatchEngine.TARGET)&&m.getName().equals("onResume")) {
                for(Instruction i:m.getImplementation().getInstructions())if(i instanceof ReferenceInstruction) {
                    Reference r=((ReferenceInstruction)i).getReference();
                    if(r instanceof MethodReference && ((MethodReference)r).getDefiningClass().equals(PatchEngine.PAYLOAD))hooks++;
                }
            }
            assertEquals(1,hooks);
        }
        KeyStore ks=KeyStore.getInstance("PKCS12");
        try(InputStream in=new FileInputStream(System.getenv("MIXER_TEST_KEYSTORE"))){ks.load(in,"test-only".toCharArray());}
        PatchEngine.sign(unsigned,signed,(PrivateKey)ks.getKey("test","test-only".toCharArray()),(X509Certificate)ks.getCertificate("test"));
        assertTrue(signed.isFile());
        System.out.println("REAL_APK_PATCH_SIGN_OK "+PatchEngine.sha256(signed));
    }
}

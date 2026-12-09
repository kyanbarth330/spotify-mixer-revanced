package org.example.spotifymixer.engine;

import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import org.jf.dexlib2.*;
import org.jf.dexlib2.iface.*;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.builder.MutableMethodImplementation;
import org.jf.dexlib2.builder.instruction.BuilderInstruction3rc;
import org.jf.dexlib2.immutable.*;
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;
import java.io.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;

/** Offline SpotEnhancer patcher with native hooks for the verified Spotify build. */
public final class Patcher {
    public static final String INPUT_SHA256 = "5c05366de31788fd0eec6e046c3610311acf5e63c15345e5bdaca6e8f09fb3b4";
    private static final String SPOTIFY_CERT_SHA256 = "6505b181933344f93893d586e399b94616183f04349cb572a9e81a3335e28ffd";
    public static final String TARGET = "Lcom/spotify/music/SpotifyMainActivity;";
    public static String hash(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] b = new byte[65536]; int n;
            while ((n = in.read(b)) != -1) md.update(b, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte b : md.digest()) s.append(String.format(Locale.ROOT, "%02x", b & 255));
        return s.toString();
    }
    public static void validate(File input) throws Exception {
        ApkVerifier.Result result;
        try { result = new ApkVerifier.Builder(input).build().verify(); }
        catch (com.android.apksig.apk.ApkFormatException error) { throw new IOException("Invalid input APK format.", error); }
        List<X509Certificate> signers = result.getSignerCertificates();
        if (!result.isVerified() || signers.size() != 1) throw new IOException("Invalid input APK signature: " + result.getErrors());
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(signers.get(0).getEncoded());
        StringBuilder fingerprint = new StringBuilder();
        for (byte value : digest) fingerprint.append(String.format(Locale.ROOT, "%02x", value & 255));
        if (!SPOTIFY_CERT_SHA256.contentEquals(fingerprint)) throw new IOException("The APK does not have the known Spotify signing certificate.");
    }
    static byte[] hook(byte[] bytes) throws Exception {
        DexBackedDexFile dex = new DexBackedDexFile(null, bytes);
        List<ClassDef> classes = new ArrayList<>(); int matches = 0;
        for (ClassDef cls : dex.getClasses()) {
            if (!TARGET.equals(cls.getType())) { classes.add(cls); continue; }
            List<Method> methods = new ArrayList<>();
            for (Method m : cls.getMethods()) {
                if (!m.getName().equals("onResume") || !m.getParameterTypes().isEmpty() || !m.getReturnType().equals("V")) { methods.add(m); continue; }
                if (m.getImplementation() == null || (m.getAccessFlags() & 8) != 0) throw new IOException("Invalid onResume hook");
                MutableMethodImplementation impl = new MutableMethodImplementation(m.getImplementation());
                impl.addInstruction(0, new BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE,
                    impl.getRegisterCount()-1, 1, new ImmutableMethodReference(
                    "Lorg/example/spotifymixer/runtime/Mixer;", "attach", Collections.singletonList("Landroid/app/Activity;"), "V")));
                methods.add(new ImmutableMethod(m.getDefiningClass(), m.getName(), m.getParameters(), m.getReturnType(),
                    m.getAccessFlags(), m.getAnnotations(), m.getHiddenApiRestrictions(), impl));
                matches++;
            }
            classes.add(new ImmutableClassDef(cls.getType(), cls.getAccessFlags(), cls.getSuperclass(), cls.getInterfaces(),
                cls.getSourceFile(), cls.getAnnotations(), cls.getFields(), methods));
        }
        if (matches != 1) throw new IOException("Expected one onResume hook; found: " + matches);
        MemoryDataStore store = new MemoryDataStore();
        DexPool.writeTo(store, new ImmutableDexFile(dex.getOpcodes(), classes));
        return store.getData();
    }
    public static List<byte[]> validateRuntime(File runtime) throws Exception { return validateRuntime(runtime, message -> {}); }
    public static List<byte[]> validateRuntime(File runtime, Consumer<String> log) throws Exception {
        List<byte[]> payloads = new ArrayList<>();
        try (InputStream in = new FileInputStream(runtime)) {
            if (in.read() == 'd') {
                try (InputStream dex = new FileInputStream(runtime)) { payloads.add(read(dex)); }
            } else {
                try (ZipFile zip = new ZipFile(runtime)) {
                    List<String> names = new ArrayList<>();
                    Enumeration<? extends ZipEntry> entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        String name = entries.nextElement().getName();
                        if (!name.matches("classes([0-9]+)?\\.dex")) throw new IOException("Unexpected runtime entry: " + name);
                        names.add(name);
                    }
                    Collections.sort(names);
                    for (String name : names) try (InputStream dex = zip.getInputStream(zip.getEntry(name))) { payloads.add(read(dex)); }
                }
            }
        }
        boolean attach = false;
        Set<String> types = new HashSet<>();
        int dexIndex=0;
        for (byte[] bytes : payloads) {
            log.accept("[CHECK] runtime/"+(dexIndex++==0?"classes.dex":"classes"+dexIndex+".dex"));
            DexBackedDexFile dex = new DexBackedDexFile(Opcodes.forApi(24), bytes);
            for (ClassDef cls : dex.getClasses()) {
                if (!(cls.getType().startsWith("Lorg/example/spotifymixer/runtime/") || cls.getType().startsWith("Lorg/example/spotifymixer/ui/")) || !types.add(cls.getType()))
                    throw new IOException("Invalid or duplicate runtime class: " + cls.getType());
                if (cls.getType().equals("Lorg/example/spotifymixer/runtime/Mixer;")) {
                    for (Method m : cls.getMethods()) {
                        if (m.getName().equals("attach") && m.getReturnType().equals("V")
                            && m.getParameterTypes().equals(Collections.singletonList("Landroid/app/Activity;"))
                            && (m.getAccessFlags() & 9) == 9 && m.getImplementation() != null) attach = true;
                    }
                }
            }
        }
        if (!attach) throw new IOException("Runtime missing Mixer.attach(Activity); build stopped");
        log.accept("[OK] Runtime validated: "+payloads.size()+" DEX, "+types.size()+" unique classes");
        return payloads;
    }
    public static void patch(File input, File runtime, File unsigned) throws Exception {
        patch(input,runtime,unsigned,message -> {});
    }
    public static void patch(File input, File runtime, File unsigned, Consumer<String> log) throws Exception {
        log.accept("[CHECK] Input SHA-256 and original APK signature");
        validate(input);
        boolean nativeHooks = INPUT_SHA256.equals(hash(input));
        log.accept(nativeHooks ? "[OK] Verified build · native hooks enabled"
            : "[OK] Spotify signature verified · version-specific native hooks unavailable");
        List<byte[]> runtimeDex = validateRuntime(runtime,log);
        try (ZipFile zip = new ZipFile(input)) {
            Map<String, byte[]> replacements = new HashMap<>();
            ZipEntry manifest = zip.getEntry("AndroidManifest.xml");
            if (manifest == null) throw new IOException("APK is missing AndroidManifest.xml.");
            try (InputStream in = zip.getInputStream(manifest)) {
                replacements.put(manifest.getName(), ManifestEditor.addActivity(read(in)));
            }
            SortedMap<Integer, ZipEntry> dexEntries = dexEntries(zip);
            List<byte[]> additions = new ArrayList<>(runtimeDex);
            if (nativeHooks) {
                byte[][] playlist = PlaylistHook.patch(readEntry(zip, dexEntries.get(1)));
                byte[][] media = MediaHook.patch(playlist[0]);
                byte[][] themed = ThemeHook.patch(readEntry(zip, dexEntries.get(4)));
                replacements.put("classes.dex", media[0]);
                replacements.put("classes4.dex", themed[0]);
                replacements.put("classes2.dex", hook(ServiceHooks.patch(readEntry(zip, dexEntries.get(2)))));
                additions.add(ThemeHook.merge(ThemeHook.merge(playlist[1], media[1]), themed[1]));
            } else {
                ZipEntry target = findActivityDex(zip, dexEntries.values());
                replacements.put(target.getName(), hook(readEntry(zip, target)));
                int mediaDexCount = 0;
                for (ZipEntry entry : dexEntries.values()) {
                    byte[] base = replacements.get(entry.getName());
                    byte[] patched = MediaActivationHook.patch(base != null ? base : readEntry(zip, entry));
                    if (patched != null) {
                        replacements.put(entry.getName(), patched);
                        mediaDexCount++;
                    }
                }
                log.accept(mediaDexCount == 0 ? "[INFO] No compatible Android media-session activation found"
                    : "[OK] Android media-session activation patched in " + mediaDexCount + " DEX file(s)");
            }
            log.accept("[BUILD] Rebuilding APK · preserve resources/native libraries · 16 KiB alignment");
            try (CountOutput counter = new CountOutput(new FileOutputStream(unsigned)); ZipOutputStream out = new ZipOutputStream(counter)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                byte[] buffer = new byte[65536];
                while (entries.hasMoreElements()) {
                    ZipEntry old = entries.nextElement(); String name = old.getName();
                    String upper = name.toUpperCase(Locale.ROOT);
                    if (upper.startsWith("META-INF/") && (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC") || upper.endsWith(".SF") || upper.equals("META-INF/MANIFEST.MF"))) continue;
                    // Source stamp identifies the original distribution and is invalid after modification.
                    if (name.equals("stamp-cert-sha256")) continue;
                    byte[] replacement = replacements.get(name);
                    if (replacement != null) {
                        put(out, name, replacement);
                        log.accept("[OK] " + name + " patched");
                        continue;
                    }
                    ZipEntry entry = new ZipEntry(name); entry.setTime(315532800000L);
                    if (old.getMethod() == ZipEntry.STORED) {
                        entry.setMethod(ZipEntry.STORED); entry.setSize(old.getSize()); entry.setCrc(old.getCrc());
                        // Valid extra field, every uncompressed entry aligned to 16 KiB.
                        int base = (int)((counter.count + 30 + name.getBytes("UTF-8").length) % 16384);
                        int pad = (16384 - base) % 16384;
                        if (pad > 0 && pad < 4) pad += 16384;
                        if (pad > 0) { byte[] extra = new byte[pad]; extra[0] = 0x35; extra[1] = (byte)0xd9;
                            extra[2] = (byte)(pad-4); extra[3] = (byte)((pad-4)>>8); entry.setExtra(extra); }
                    }
                    out.putNextEntry(entry);
                    try (InputStream in = zip.getInputStream(old)) { int n; while ((n=in.read(buffer))!=-1) out.write(buffer,0,n); }
                    out.closeEntry();
                    if(name.matches("classes([0-9]+)?\\.dex"))log.accept("[KEEP] "+name+" unchanged");
                }
                int number = dexEntries.size() + 1;
                for (byte[] dex : additions) {
                    String name = "classes" + number++ + ".dex";
                    put(out, name, dex);
                    log.accept("[ADD] " + name + " · SpotEnhancer runtime or relocated hooks");
                }
            }
        } catch (Exception e) { log.accept("[ERROR] Patching stopped: "+e.getClass().getSimpleName());unsigned.delete(); throw e; }
    }
    static SortedMap<Integer, ZipEntry> dexEntries(ZipFile zip) throws IOException {
        SortedMap<Integer, ZipEntry> dex = new TreeMap<>();
        Set<String> names = new HashSet<>();
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (!names.add(name)) throw new IOException("Duplicate APK entry: " + name);
            if (name.equals("classes.dex")) dex.put(1, entry);
            else if (name.matches("classes[0-9]+[.]dex")) {
                int number = Integer.parseInt(name.substring(7, name.length() - 4));
                if (number < 2 || !name.equals("classes" + number + ".dex")) throw new IOException("Invalid DEX name: " + name);
                dex.put(number, entry);
            }
        }
        if (dex.isEmpty() || dex.lastKey() != dex.size()) throw new IOException("Incomplete APK DEX sequence.");
        return dex;
    }

    static ZipEntry findActivityDex(ZipFile zip, Collection<ZipEntry> entries) throws IOException {
        ZipEntry target = null;
        for (ZipEntry entry : entries) {
            DexBackedDexFile dex = new DexBackedDexFile(null, readEntry(zip, entry));
            for (ClassDef cls : dex.getClasses()) {
                String type = cls.getType();
                if (type.startsWith("Lorg/example/spotifymixer/")) throw new IOException("SpotEnhancer classes already present.");
                if (TARGET.equals(type)) {
                    if (target != null) throw new IOException("More than one SpotifyMainActivity found.");
                    target = entry;
                }
            }
        }
        if (target == null) throw new IOException("SpotifyMainActivity was not found on this build.");
        return target;
    }

    private static byte[] readEntry(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) { return read(in); }
    }

    public static void sign(File unsigned, File signed, PrivateKey key, X509Certificate cert) throws Exception {sign(unsigned,signed,key,cert,message -> {});}
    public static void sign(File unsigned, File signed, PrivateKey key, X509Certificate cert, Consumer<String> log) throws Exception {
        try {
            log.accept("[SIGN] APK Signature Scheme v2 + v3");
            ApkSigner.SignerConfig config = new ApkSigner.SignerConfig.Builder("mixer", key, Collections.singletonList(cert)).build();
            new ApkSigner.Builder(Collections.singletonList(config)).setInputApk(unsigned).setOutputApk(signed)
                .setMinSdkVersion(24).setV1SigningEnabled(false).setV2SigningEnabled(true).setV3SigningEnabled(true).setV4SigningEnabled(false).build().sign();
            log.accept("[CHECK] Signed APK integrity and signature");
            ApkVerifier.Result result = new ApkVerifier.Builder(signed).setMinCheckedPlatformVersion(24).build().verify();
            if (!result.isVerified() || !result.isVerifiedUsingV2Scheme()) throw new IOException("Invalid output signature: " + result.getErrors());
            log.accept("[OK] Output signature verified");
        } catch (Exception e) { log.accept("[ERROR] Signing/verification stopped");signed.delete(); throw e; }
    }
    private static byte[] read(InputStream in) throws IOException { ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] b = new byte[65536]; int n; while ((n=in.read(b))!=-1) out.write(b,0,n); return out.toByteArray(); }
    private static void put(ZipOutputStream out, String name, byte[] bytes) throws IOException { ZipEntry e = new ZipEntry(name); e.setTime(315532800000L); out.putNextEntry(e); out.write(bytes); out.closeEntry(); }
    private static final class CountOutput extends FilterOutputStream {
        long count;
        CountOutput(OutputStream out) { super(out); }
        public void write(int b) throws IOException { out.write(b); count++; }
        public void write(byte[] b,int o,int n) throws IOException { out.write(b,o,n); count+=n; }
    }
}

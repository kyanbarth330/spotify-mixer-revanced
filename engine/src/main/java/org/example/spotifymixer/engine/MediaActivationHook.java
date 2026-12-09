package org.example.spotifymixer.engine;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.jf.dexlib2.Opcode;
import org.jf.dexlib2.builder.MutableMethodImplementation;
import org.jf.dexlib2.builder.instruction.BuilderInstruction35c;
import org.jf.dexlib2.builder.instruction.BuilderInstruction3rc;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.instruction.FiveRegisterInstruction;
import org.jf.dexlib2.iface.instruction.Instruction;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.jf.dexlib2.iface.instruction.RegisterRangeInstruction;
import org.jf.dexlib2.iface.reference.MethodReference;
import org.jf.dexlib2.immutable.ImmutableClassDef;
import org.jf.dexlib2.immutable.ImmutableDexFile;
import org.jf.dexlib2.immutable.ImmutableMethod;
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;

/** Connects tools at Android's MediaSession activation call, independent of Spotify class names. */
final class MediaActivationHook {
    private static final String SESSION = "Landroid/media/session/MediaSession;";
    private static final ImmutableMethodReference CAPTURE = new ImmutableMethodReference(
        "Lorg/example/spotifymixer/runtime/MediaToolsRuntime;", "setActiveAndCapture",
        Arrays.asList(SESSION, "Z"), "V");

    private MediaActivationHook() {}

    static byte[] patch(byte[] original) throws IOException {
        DexBackedDexFile dex = new DexBackedDexFile(null, original);
        if (dex.getMethodSection().size() >= 65536) return null;
        if (dex.getMethodSection().stream().noneMatch(MediaActivationHook::isActivation)) return null;
        List<ClassDef> classes = new ArrayList<>();
        boolean changed = false;
        for (ClassDef cls : dex.getClasses()) {
            List<Method> methods = new ArrayList<>();
            boolean classChanged = false;
            for (Method method : cls.getMethods()) {
                Method rewritten = patchMethod(method);
                classChanged |= rewritten != method;
                methods.add(rewritten);
            }
            changed |= classChanged;
            classes.add(classChanged ? new ImmutableClassDef(cls.getType(), cls.getAccessFlags(),
                cls.getSuperclass(), cls.getInterfaces(), cls.getSourceFile(), cls.getAnnotations(),
                cls.getFields(), methods) : cls);
        }
        if (!changed) return null;
        MemoryDataStore store = new MemoryDataStore();
        DexPool.writeTo(store, new ImmutableDexFile(dex.getOpcodes(), classes));
        return store.getData();
    }

    private static boolean isActivation(MethodReference method) {
        return SESSION.equals(method.getDefiningClass()) && "setActive".equals(method.getName())
            && "V".equals(method.getReturnType()) && method.getParameterTypes().equals(Collections.singletonList("Z"));
    }

    private static boolean isActivationCall(Instruction instruction) {
        Opcode opcode = instruction.getOpcode();
        return (opcode == Opcode.INVOKE_VIRTUAL || opcode == Opcode.INVOKE_VIRTUAL_RANGE)
            && isActivation((MethodReference) ((ReferenceInstruction) instruction).getReference());
    }

    private static Method patchMethod(Method method) {
        if (method.getImplementation() == null) return method;
        boolean containsActivation = false;
        for (Instruction instruction : method.getImplementation().getInstructions()) {
            if (isActivationCall(instruction)) {
                containsActivation = true;
                break;
            }
        }
        if (!containsActivation) return method;
        MutableMethodImplementation rewritten = new MutableMethodImplementation(method.getImplementation());
        for (int index = 0; index < rewritten.getInstructions().size(); index++) {
            Instruction instruction = rewritten.getInstructions().get(index);
            if (!isActivationCall(instruction)) continue;
            if (instruction.getOpcode() == Opcode.INVOKE_VIRTUAL_RANGE) {
                RegisterRangeInstruction call = (RegisterRangeInstruction) instruction;
                rewritten.replaceInstruction(index, new BuilderInstruction3rc(
                    Opcode.INVOKE_STATIC_RANGE, call.getStartRegister(), 2, CAPTURE));
            } else {
                FiveRegisterInstruction call = (FiveRegisterInstruction) instruction;
                rewritten.replaceInstruction(index, new BuilderInstruction35c(
                    Opcode.INVOKE_STATIC, 2, call.getRegisterC(), call.getRegisterD(), 0, 0, 0, CAPTURE));
            }
        }
        return new ImmutableMethod(method.getDefiningClass(), method.getName(), method.getParameters(),
            method.getReturnType(), method.getAccessFlags(), method.getAnnotations(),
            method.getHiddenApiRestrictions(), rewritten);
    }
}

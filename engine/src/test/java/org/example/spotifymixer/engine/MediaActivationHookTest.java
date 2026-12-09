package org.example.spotifymixer.engine;

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import org.jf.dexlib2.Opcode;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.instruction.FiveRegisterInstruction;
import org.jf.dexlib2.iface.instruction.Instruction;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.jf.dexlib2.iface.instruction.RegisterRangeInstruction;
import org.jf.dexlib2.iface.reference.MethodReference;
import org.jf.dexlib2.immutable.*;
import org.jf.dexlib2.immutable.instruction.*;
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaActivationHookTest {
    @Test public void redirectsBothCallFormatsWithoutChangingRegisters() throws Exception {
        String session = "Landroid/media/session/MediaSession;";
        String wrapper = "Lfixture/Playback;";
        ImmutableMethodReference activate = new ImmutableMethodReference(session, "setActive",
            Collections.singletonList("Z"), "V");
        ImmutableMethod method = new ImmutableMethod(wrapper, "publish", Collections.emptyList(), "V",
            9, Collections.emptySet(), Collections.emptySet(), new ImmutableMethodImplementation(20,
                Arrays.asList(new ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 4, 7, 0, 0, 0, activate),
                    new ImmutableInstruction3rc(Opcode.INVOKE_VIRTUAL_RANGE, 18, 2, activate),
                    new ImmutableInstruction10x(Opcode.RETURN_VOID)), Collections.emptyList(), Collections.emptyList()));
        ImmutableClassDef cls = new ImmutableClassDef(wrapper, 1, "Ljava/lang/Object;",
            Collections.emptyList(), null, Collections.emptySet(), Collections.emptyList(),
            Collections.singletonList(method));
        MemoryDataStore store = new MemoryDataStore();
        DexPool.writeTo(store, new ImmutableDexFile(Opcodes.forApi(24), Collections.singletonList(cls)));
        byte[] patched = MediaActivationHook.patch(store.getData());
        assertNotNull(patched);
        Method rewritten = new DexBackedDexFile(null, patched).getClasses().iterator().next().getMethods().iterator().next();
        Iterator<? extends Instruction> code = rewritten.getImplementation().getInstructions().iterator();
        Instruction compact = code.next();
        assertEquals(Opcode.INVOKE_STATIC, compact.getOpcode());
        assertEquals(4, ((FiveRegisterInstruction) compact).getRegisterC());
        assertEquals(7, ((FiveRegisterInstruction) compact).getRegisterD());
        MethodReference target = (MethodReference) ((ReferenceInstruction) compact).getReference();
        assertEquals("setActiveAndCapture", target.getName());
        assertEquals(Arrays.asList(session, "Z"), target.getParameterTypes());
        Instruction range = code.next();
        assertEquals(Opcode.INVOKE_STATIC_RANGE, range.getOpcode());
        assertEquals(18, ((RegisterRangeInstruction) range).getStartRegister());
        assertEquals(target, ((ReferenceInstruction) range).getReference());
        assertEquals(Opcode.RETURN_VOID, code.next().getOpcode());
    }
}

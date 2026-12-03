package top.npcpathfindinglegacy.attachment;

import java.io.IOException;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Checks real dependency bytecode without initializing Minecraft or starting a world. */
public final class AttachmentMixinSelfCheck {
    private AttachmentMixinSelfCheck() {}

    public static void run() throws IOException {
        int checked = 0;
        for (String name : List.of("MixinEntityAttachment", "MixinNpcAttachment", "MixinMobAttachment",
                                  "client/MixinAttachmentRenderer")) {
            ClassNode mixin = readClass("top/npcpathfindinglegacy/mixin/" + name);
            if (name.equals("MixinNpcAttachment")) {
                long staticRegistrations = mixin.methods.stream().filter(m -> m.name.equals("<clinit>"))
                    .flatMap(m -> java.util.Arrays.stream(m.instructions.toArray()))
                    .filter(i -> i instanceof MethodInsnNode call
                        && call.owner.equals("net/minecraft/network/syncher/SynchedEntityData") && call.name.equals("defineId")).count();
                if (staticRegistrations != 1) throw new AssertionError("NPC metadata must register during the merged entity class initializer");
                ClassNode state = readClass("top/npcpathfindinglegacy/attachment/AttachmentState");
                boolean lateRegistration = state.methods.stream().flatMap(m -> java.util.Arrays.stream(m.instructions.toArray()))
                    .anyMatch(i -> i instanceof MethodInsnNode call
                        && call.owner.equals("net/minecraft/network/syncher/SynchedEntityData") && call.name.equals("defineId"));
                if (lateRegistration) throw new AssertionError("Lazy attachment state must not allocate entity metadata IDs");
            }
            AnnotationNode declaration = mixin.invisibleAnnotations.stream()
                .filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")).findFirst().orElseThrow();
            @SuppressWarnings("unchecked")
            List<Type> targets = (List<Type>) value(declaration, "value");
            ClassNode target = readClass(targets.getFirst().getInternalName());
            for (var handler : mixin.methods) {
                if (handler.visibleAnnotations == null) continue;
                for (var injection : handler.visibleAnnotations) {
                    if (!injection.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")) continue;
                    @SuppressWarnings("unchecked")
                    List<String> selectors = (List<String>) value(injection, "method");
                    @SuppressWarnings("unchecked")
                    List<AnnotationNode> points = (List<AnnotationNode>) value(injection, "at");
                    for (String selector : selectors) {
                        var methods = target.methods.stream()
                            .filter(m -> selector.equals(m.name) || selector.equals(m.name + m.desc)).toList();
                        if (methods.isEmpty()) throw new AssertionError(name + " targets missing method " + target.name + "." + selector);
                        for (var method : methods) {
                            Type[] arguments = Type.getArgumentTypes(handler.desc);
                            Type[] expected = Type.getArgumentTypes(method.desc);
                            if (arguments.length != expected.length + 1)
                                throw new AssertionError(name + ": incorrect callback arguments for " + selector);
                            for (int i = 0; i < expected.length; i++) {
                                if (!arguments[i].equals(expected[i]))
                                    throw new AssertionError(name + ": incorrect callback argument " + i + " for " + selector);
                            }
                            String callback = Type.getReturnType(method.desc).equals(Type.VOID_TYPE)
                                ? "org/spongepowered/asm/mixin/injection/callback/CallbackInfo"
                                : "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
                            if (!arguments[expected.length].getInternalName().equals(callback))
                                throw new AssertionError(name + ": incorrect callback type for " + selector);
                            for (var point : points) {
                                if (!"INVOKE".equals(value(point, "value"))) continue;
                                String invoked = (String) value(point, "target");
                                boolean found = false;
                                for (var instruction : method.instructions) {
                                    if (instruction instanceof MethodInsnNode call
                                        && invoked.equals("L" + call.owner + ";" + call.name + call.desc)) found = true;
                                }
                                if (!found) throw new AssertionError(name + ": missing invocation " + invoked + " in " + selector);
                            }
                        }
                        checked++;
                    }
                }
            }
        }
        if (checked != 18) throw new AssertionError("Expected 18 attachment injections, checked " + checked);
        System.out.println("Attachment mixin checks passed: 18 real target methods, callback signatures, renderer invocation points and early metadata registration");
    }

    private static ClassNode readClass(String name) throws IOException {
        try (var stream = AttachmentMixinSelfCheck.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (stream == null) throw new AssertionError("Missing dependency class " + name);
            var node = new ClassNode();
            new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }
    }

    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }
}

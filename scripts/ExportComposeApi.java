import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import org.jetbrains.org.objectweb.asm.*;
import org.jetbrains.org.objectweb.asm.tree.*;
import org.jetbrains.kotlin.metadata.ProtoBuf;
import org.jetbrains.kotlin.metadata.jvm.deserialization.*;

// Compile-only snapshot. Never ship this jar in either APK or pack.
class ExportComposeApi implements Opcodes {
    static int api(int flags) {
        // Kotlin metadata stores visibility after HAS_ANNOTATIONS.
        return (flags & 14) == 0 ? flags | 6 : flags;
    }
    static void expose(AnnotationNode a) throws Exception {
        if (!a.desc.equals("Lkotlin/Metadata;")) return;
        var v=a.values;
        int i=v.indexOf("d1")+1;
        int k=v.contains("k") ? (Integer)v.get(v.indexOf("k")+1) : 1;
        if (i==0 || (k!=1 && k!=2 && k!=5)) return;
        var bytes=BitEncoding.decodeBytes(((List<?>)v.get(i)).toArray(String[]::new));
        var input=new ByteArrayInputStream(bytes);
        var output=new ByteArrayOutputStream();
        var reg=JvmProtoBufUtil.INSTANCE.getEXTENSION_REGISTRY();
        org.jetbrains.kotlin.metadata.jvm.JvmProtoBuf.StringTableTypes.parseDelimitedFrom(input,reg).writeDelimitedTo(output);
        if(k==1) {
            var c=ProtoBuf.Class.parseFrom(input,reg).toBuilder();
            c.setFlags(api(c.getFlags()));
            for(int j=0;j<c.getFunctionCount();j++){
                var f=c.getFunction(j);
                c.setFunction(j,f.toBuilder().setFlags(api(f.getFlags())));
            }
            for(int j=0;j<c.getPropertyCount();j++){
                var p=c.getProperty(j);
                var prop=p.toBuilder().setFlags(api(p.getFlags()));
                if(p.hasSetterFlags()) prop.setSetterFlags(api(p.getSetterFlags()));
                if(p.hasGetterFlags()) prop.setGetterFlags(api(p.getGetterFlags()));
                c.setProperty(j,prop);
            }
            c.build().writeTo(output);
        } else {
            var c=ProtoBuf.Package.parseFrom(input,reg).toBuilder();
            for(int j=0;j<c.getFunctionCount();j++){
                var f=c.getFunction(j);
                c.setFunction(j,f.toBuilder().setFlags(api(f.getFlags())));
            }
            for(int j=0;j<c.getPropertyCount();j++){
                var p=c.getProperty(j);
                var prop=p.toBuilder().setFlags(api(p.getFlags()));
                if(p.hasSetterFlags()) prop.setSetterFlags(api(p.getSetterFlags()));
                if(p.hasGetterFlags()) prop.setGetterFlags(api(p.getGetterFlags()));
                c.setProperty(j,prop);
            }
            c.build().writeTo(output);
        }
        v.set(i,Arrays.asList(BitEncoding.encodeBytes(output.toByteArray())));
    }
    static byte[] stub(byte[] bytes) throws Exception {
        var c=new ClassNode();
        new ClassReader(bytes).accept(c,ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        if(c.visibleAnnotations!=null) for(var a:c.visibleAnnotations) expose(a);
        c.fields.removeIf(f -> (f.access & ACC_PUBLIC)==0);
        if(c.name.endsWith("/BuildConfig")) c.fields.removeIf(f -> !Set.of("VERSION_NAME","VESPER_SDK_HOME","DEBUG").contains(f.name));
        c.methods.removeIf(m -> (m.access & ACC_PUBLIC)==0 || m.name.startsWith("access$"));
        for(var m:c.methods) if((m.access & (ACC_ABSTRACT|ACC_NATIVE))==0) {
            m.visitCode();
            m.visitInsn(ACONST_NULL);
            m.visitInsn(ATHROW);
            m.visitMaxs(1,Type.getArgumentsAndReturnSizes(m.desc)>>2);
            m.visitEnd();
        }
        var w=new ClassWriter(0);
        c.accept(w);
        return w.toByteArray();
    }
    static void add(JarOutputStream out,String name,byte[] data) throws Exception {
        var e=new JarEntry(name);
        e.setTime(0);
        out.putNextEntry(e);
        out.write(data);
        out.closeEntry();
    }
    public static void main(String[] args) throws Exception {
        Path host=Path.of(args[0]);
        var names=new TreeSet<String>();
        for(String line:Files.readAllLines(Path.of("scripts/original-api.txt"))) {
            if(line.isBlank()) continue;
            names.add(line+".class");
            try(var paths=Files.list(host.resolve(line).getParent())){
                paths.map(host::relativize).map(Path::toString)
                    .filter(s->s.startsWith(line+"$") && s.substring(line.length()+1).matches("[A-Z][a-zA-Z0-9_]*[.]class"))
                    .forEach(names::add);
            }
        }
        try(var out=new JarOutputStream(Files.newOutputStream(Path.of(args[2])))){
            for(var name:names) add(out,name,stub(Files.readAllBytes(host.resolve(name))));
            try(var files=Files.list(host.resolve("META-INF"))){
                for(var p:files.toList()) if(p.toString().endsWith(".kotlin_module"))
                    add(out,"META-INF/"+p.getFileName(),Files.readAllBytes(p));
            }
            String cfg="in/nishantapps/vesper/BuildConfig.class";
            add(out,cfg,stub(Files.readAllBytes(Path.of(args[1]).resolve(cfg))));
        }
    }
}

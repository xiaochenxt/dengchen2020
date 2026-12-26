package io.github.dengchen2020.core.utils.bean;

import org.springframework.asm.ClassVisitor;
import org.springframework.asm.Label;
import org.springframework.asm.Type;
import org.springframework.cglib.core.*;

import java.beans.PropertyDescriptor;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;

/**
 * 扩展Spring的BeanCopier，增加更多功能，详见：{@link org.springframework.cglib.beans.BeanCopier}
 * @author xiaochen
 * @since 2025/1/6
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public abstract class BeanCopier
{
    private static final BeanCopierKey KEY_FACTORY =
            (BeanCopierKey) KeyFactory.create(BeanCopierKey.class);
    private static final Type CONVERTER =
            TypeUtils.parseType("io.github.dengchen2020.core.utils.bean.Converter");
    private static final Type BEAN_COPIER =
            TypeUtils.parseType("io.github.dengchen2020.core.utils.bean.BeanCopier");
    private static final Signature COPY =
            new Signature("copy", Type.VOID_TYPE, new Type[]{ Constants.TYPE_OBJECT, Constants.TYPE_OBJECT, CONVERTER });
    private static final Signature CONVERT =
            TypeUtils.parseSignature("Object convert(Object, Class, Object, String)");

    interface BeanCopierKey {
        Object newInstance(String source, String target, boolean useConverter);
    }

    public static BeanCopier create(Class source, Class target, boolean useConverter) {
        Generator gen = new Generator();
        gen.setSource(source);
        gen.setTarget(target);
        gen.setUseConverter(useConverter);
        return gen.create();
    }

    /** 新入口在生成期排除属性，不调用被忽略属性的 getter/setter。 */
    static BeanCopier create(Class<?> source, Class<?> target, Set<String> ignored) {
        if (ignored.isEmpty()) return create(source, target, false);
        Generator gen = new Generator();
        gen.setSource(source);
        gen.setTarget(target);
        gen.ignored = Set.copyOf(ignored);
        return gen.create();
    }

    abstract public void copy(Object from, Object to, Converter converter);

    public static class Generator extends AbstractClassGenerator {
        private static final Source SOURCE = new Source(BeanCopier.class.getName());
        private static final Set<Class<?>> PRIMITIVE_WRAPPERS = Set.of(
                Boolean.class, Byte.class, Short.class, Character.class,
                Integer.class, Long.class, Float.class, Double.class);
        private Class source;
        private Class target;
        private boolean useConverter;
        private Set<String> ignored = Set.of();

        public Generator() {
            super(SOURCE);
        }

        public void setSource(Class source) {
            this.source = source;
            // spring补丁开始
            setContextClass(source);
            setNamePrefix(source.getName());
            // spring补丁结束
        }

        public void setTarget(Class target) {
            this.target = target;
            // spring补丁开始
            setContextClass(target);
            setNamePrefix(target.getName());
            // spring补丁结束
        }

        public void setUseConverter(boolean useConverter) {
            this.useConverter = useConverter;
        }

        @Override
        protected ClassLoader getDefaultClassLoader() {
            return source.getClassLoader();
        }

        @Override
        protected ProtectionDomain getProtectionDomain() {
            return ReflectUtils.getProtectionDomain(source);
        }

        public BeanCopier create() {
            Object key = KEY_FACTORY.newInstance(source.getName(), target.getName(), useConverter);
            if (!ignored.isEmpty()) key = List.of(key, ignored);
            return (BeanCopier)super.create(key);
        }

        @Override
        public void generateClass(ClassVisitor v) {
            Type sourceType = Type.getType(source);
            Type targetType = Type.getType(target);
            ClassEmitter ce = new ClassEmitter(v);
            ce.begin_class(Constants.V1_8,
                    Constants.ACC_PUBLIC,
                    getClassName(),
                    BEAN_COPIER,
                    null,
                    Constants.SOURCE_FILE);

            EmitUtils.null_constructor(ce);
            CodeEmitter e = ce.begin_method(Constants.ACC_PUBLIC, COPY, null);
            PropertyDescriptor[] setters = ReflectUtils.getBeanSetters(target);

            Map names = new HashMap();
            if (source.isRecord()) {
                for (RecordComponent rc : source.getRecordComponents()) {
                    if (!names.containsKey(rc.getName())) {
                        try {
                            names.put(rc.getName(), new PropertyDescriptor(rc.getName(), rc.getAccessor(), null));
                        } catch (java.beans.IntrospectionException ex) {
                            throw new IllegalArgumentException("Failed to read Record component accessor: " + rc.getName(), ex);
                        }
                    }
                }
            } else {
                PropertyDescriptor[] getters = ReflectUtils.getBeanGetters(source);
                for (PropertyDescriptor getter : getters) {
                    names.put(getter.getName(), getter);
                }
            }
            Local targetLocal = e.make_local();
            Local sourceLocal = e.make_local();
            if (useConverter) {
                e.load_arg(1);
                e.checkcast(targetType);
                e.store_local(targetLocal);
                e.load_arg(0);
                e.checkcast(sourceType);
                e.store_local(sourceLocal);
            } else {
                e.load_arg(1);
                e.checkcast(targetType);
                e.load_arg(0);
                e.checkcast(sourceType);
            }
            for (PropertyDescriptor setter : setters) {
                if (ignored.contains(setter.getName())) continue;
                PropertyDescriptor getter = (PropertyDescriptor)names.get(setter.getName());
                if (getter != null) {
                    Method getterMethod = getter.getReadMethod();
                    MethodInfo read = ReflectUtils.getMethodInfo(getterMethod);
                    MethodInfo write = ReflectUtils.getMethodInfo(setter.getWriteMethod());
                    Signature readSignature = read.getSignature();
                    Signature writeSignature = write.getSignature();
                    boolean isPrimitive = getterMethod.getReturnType().isPrimitive();
                    if (useConverter) {
                        e.load_local(sourceLocal);
                        Label nonNull = null;
                        if (!isPrimitive) {
                            nonNull = new Label();
                            e.dup();
                            e.invoke_virtual(sourceType, readSignature);
                            e.ifnull(nonNull);
                        }

                        Type setterType = writeSignature.getArgumentTypes()[0];
                        e.load_local(targetLocal);
                        e.load_arg(2);
                        e.load_local(sourceLocal);
                        e.invoke_virtual(sourceType, readSignature);
                        e.box(readSignature.getReturnType());
                        EmitUtils.load_class(e, setterType);
                        e.push(writeSignature.getName());
                        e.push(setter.getName());
                        e.invoke_interface(CONVERTER, CONVERT);
                        e.unbox_or_zero(setterType);
                        e.invoke_virtual(targetType, writeSignature);

                        if (!isPrimitive) e.mark(nonNull);
                    } else if (compatible(getter, setter)) {
                        Label nonNull = null;
                        if (!isPrimitive) {
                            nonNull = new Label();
                            e.dup();
                            e.invoke_virtual(sourceType, readSignature);
                            e.ifnull(nonNull);
                        }

                        e.dup2();
                        e.invoke_virtual(sourceType, readSignature);

                        Class getterType = getter.getPropertyType();
                        Class setterType = setter.getPropertyType();
                        if (isTextConvertible(getterType, setterType)) {
                            if (setterType == String.class) {
                                if (getterType.isPrimitive()) {
                                    // 基本类型直接调用包装类的 toString(基本类型)，不装箱
                                    var wrapperType = Type.getType(getWrapperType(getterType));
                                    e.invoke_static(wrapperType, new Signature("toString",
                                            Type.getType(String.class), new Type[]{Type.getType(getterType)}), false);
                                } else {
                                    e.invoke_static(Type.getType(String.class), new Signature("valueOf",
                                            Type.getType(String.class), new Type[]{Constants.TYPE_OBJECT}), false);
                                }
                            } else {
                                parseText(e, setterType);
                            }
                        } else if (getterType.isPrimitive() && !setterType.isPrimitive()) {
                            e.box(readSignature.getReturnType());
                        } else if (!getterType.isPrimitive() && setterType.isPrimitive()) {
                            e.unbox_or_zero(writeSignature.getArgumentTypes()[0]);
                        }

                        e.invoke_virtual(targetType, writeSignature);

                        if (!isPrimitive) e.mark(nonNull);
                    }
                }
            }
            e.return_value();
            e.end_method();
            ce.end_class();
        }

        private static boolean compatible(PropertyDescriptor getter, PropertyDescriptor setter) {
            // TODO: 允许自动扩大转换？
            Class getterType = getter.getPropertyType();
            Class setterType = setter.getPropertyType();
            if (setterType.isAssignableFrom(getterType)) return true;
            if (isPrimitiveWrapperPair(getterType, setterType)) return true;
            return isTextConvertible(getterType, setterType);
        }

        private static boolean isTextConvertible(Class getterType, Class setterType) {
            if (setterType == String.class) {
                return getterType != void.class && (getterType.isPrimitive() || PRIMITIVE_WRAPPERS.contains(getterType));
            }
            if (getterType == String.class) {
                return setterType != void.class && (setterType.isPrimitive() || PRIMITIVE_WRAPPERS.contains(setterType));
            }
            return false;
        }

        /** 栈顶为源 String，解析为目标基本类型/包装类；格式非法时运行期直接抛出。 */
        private static void parseText(CodeEmitter e, Class setterType) {
            if (setterType == char.class || setterType == Character.class) {
                e.push(0);
                e.invoke_virtual(Type.getType(String.class), new Signature("charAt", Type.CHAR_TYPE, new Type[]{Type.INT_TYPE}));
                if (setterType == Character.class) e.box(Type.CHAR_TYPE);
                return;
            }
            var primitive = setterType.isPrimitive() ? setterType : primitiveOf(setterType);
            var wrapperType = Type.getType(getWrapperType(primitive));
            if (setterType.isPrimitive()) {
                // 原始类型目标用 parseXxx(String) 直接得原始值，避免 valueOf 装箱再拆箱
                e.invoke_static(wrapperType, new Signature(parseMethodName(primitive), Type.getType(primitive),
                        new Type[]{Type.getType(String.class)}), false);
            } else {
                e.invoke_static(wrapperType, new Signature("valueOf", wrapperType, new Type[]{Type.getType(String.class)}), false);
            }
        }

        private static String parseMethodName(Class primitive) {
            if (primitive == boolean.class) return "parseBoolean";
            if (primitive == byte.class) return "parseByte";
            if (primitive == short.class) return "parseShort";
            if (primitive == int.class) return "parseInt";
            if (primitive == long.class) return "parseLong";
            if (primitive == float.class) return "parseFloat";
            if (primitive == double.class) return "parseDouble";
            throw new IllegalArgumentException("Not a parsable primitive type: " + primitive);
        }

        private static Class primitiveOf(Class wrapperType) {
            if (wrapperType == Integer.class) return int.class;
            if (wrapperType == Long.class) return long.class;
            if (wrapperType == Double.class) return double.class;
            if (wrapperType == Float.class) return float.class;
            if (wrapperType == Boolean.class) return boolean.class;
            if (wrapperType == Byte.class) return byte.class;
            if (wrapperType == Short.class) return short.class;
            if (wrapperType == Character.class) return char.class;
            throw new IllegalArgumentException("Not a primitive wrapper type: " + wrapperType);
        }

        private static boolean isPrimitiveWrapperPair(Class getterType, Class setterType) {
            if (getterType.isPrimitive()) return getWrapperType(getterType) == setterType;
            if (setterType.isPrimitive()) return getWrapperType(setterType) == getterType;
            return false;
        }

        private static Class getWrapperType(Class primitiveType) {
            if (primitiveType == int.class) return Integer.class;
            if (primitiveType == long.class) return Long.class;
            if (primitiveType == double.class) return Double.class;
            if (primitiveType == float.class) return Float.class;
            if (primitiveType == boolean.class) return Boolean.class;
            if (primitiveType == byte.class) return Byte.class;
            if (primitiveType == short.class) return Short.class;
            if (primitiveType == char.class) return Character.class;
            throw new IllegalArgumentException("Not a primitive type: " + primitiveType);
        }

        @Override
        protected Object firstInstance(Class type) {
            return ReflectUtils.newInstance(type);
        }

        @Override
        protected Object nextInstance(Object instance) {
            return instance;
        }

    }
}

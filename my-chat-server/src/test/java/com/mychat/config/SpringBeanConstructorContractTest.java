package com.mychat.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring 构造器选择契约：多构造器的组件必须显式标注一个 {@code @Autowired}，或者有无参构造。
 * <p>
 * 否则 Spring 会去找无参构造并报 "No default constructor found"——单测直接 new 不会暴露，
 * 只有真实启动才会炸。
 */
class SpringBeanConstructorContractTest {

    /** 扫描所有 @Component / @Service，校验多构造器组件的选择规则。 */
    @Test
    void multiConstructorBeansMustDeclareAutowired() throws Exception {
        List<String> violations = new ArrayList<>();
        for (Class<?> type : components()) {
            if (type.isInterface() || java.lang.reflect.Modifier.isAbstract(type.getModifiers())) {
                continue;
            }
            Constructor<?>[] constructors = type.getConstructors();
            if (constructors.length <= 1) {
                continue;
            }
            long annotated = java.util.Arrays.stream(constructors)
                    .filter(constructor -> constructor.isAnnotationPresent(Autowired.class))
                    .count();
            boolean hasNoArg = java.util.Arrays.stream(constructors)
                    .anyMatch(constructor -> constructor.getParameterCount() == 0);
            if (annotated != 1 && !hasNoArg) {
                violations.add(type.getName() + " 有 " + constructors.length
                        + " 个公开构造器，但既未标注 @Autowired 也没有无参构造");
            }
        }
        assertThat(violations).as("Spring 无法选择构造器的组件").isEmpty();
    }

    /** 扫描 com.mychat 下被 Spring 管理的组件类。 */
    private static List<Class<?>> components() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Component.class));
        scanner.addIncludeFilter(new AnnotationTypeFilter(Service.class));
        List<Class<?>> types = new ArrayList<>();
        for (BeanDefinition definition : scanner.findCandidateComponents("com.mychat")) {
            String name = definition.getBeanClassName();
            if (name != null) {
                types.add(Class.forName(name));
            }
        }
        return types;
    }
}

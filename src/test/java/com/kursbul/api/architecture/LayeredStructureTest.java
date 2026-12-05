package com.kursbul.api.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.Entity;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.data.repository.Repository;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;

/**
 * The layer-first package rules (see CLAUDE.md, "Code layout"): controller / service (interface) / service/impl /
 * repository / entity / dto / ... Plain classpath scanning, no extra library.
 */
class LayeredStructureTest {

    private static final String BASE = "com.kursbul.api";

    @Test
    void packagesFollowTheLayers() throws IOException {
        List<String> problems = new ArrayList<>();

        // Every @Service is service.<area>.impl.<Name>Impl and implements <Name> from service.<area>.
        for (Class<?> c : scan(new AnnotationTypeFilter(Service.class))) {
            String pkg = c.getPackageName();
            if (!pkg.matches("com\\.kursbul\\.api\\.service\\.[a-z]+\\.impl")) {
                problems.add(c.getName() + " is a @Service but not in service.<area>.impl");
                continue;
            }
            if (!c.getSimpleName().endsWith("Impl")) {
                problems.add(c.getName() + " is a @Service but its name does not end with Impl");
                continue;
            }
            String parentPkg = pkg.substring(0, pkg.length() - ".impl".length());
            String interfaceName = parentPkg + "." + c.getSimpleName().substring(0, c.getSimpleName().length() - "Impl".length());
            boolean implementsIt = false;
            for (Class<?> i : c.getInterfaces()) {
                if (i.getName().equals(interfaceName)) {
                    implementsIt = true;
                }
            }
            if (!implementsIt) {
                problems.add(c.getName() + " does not implement " + interfaceName);
            }
        }

        // Controllers, entities and repositories.
        for (Class<?> c : scan(new AnnotationTypeFilter(RestController.class), new AnnotationTypeFilter(Controller.class))) {
            if (!c.getPackageName().startsWith(BASE + ".controller.")) {
                problems.add(c.getName() + " is a controller but not in controller.<area>");
            }
        }
        for (Class<?> c : scan(new AnnotationTypeFilter(Entity.class))) {
            if (!c.getPackageName().startsWith(BASE + ".entity.")) {
                problems.add(c.getName() + " is an @Entity but not in entity.<area>");
            }
        }
        for (Class<?> c : scan(new AssignableTypeFilter(Repository.class))) {
            if (c.isInterface() && !c.getPackageName().startsWith(BASE + ".repository.")) {
                problems.add(c.getName() + " is a repository but not in repository.<area>");
            }
        }

        // Nothing is left in the old common package (main or test classes).
        var common = new PathMatchingResourcePatternResolver().getResources("classpath*:com/kursbul/api/common/**/*.class");
        if (common.length > 0) {
            problems.add(common.length + " class file(s) are left under com.kursbul.api.common");
        }

        assertThat(problems).isEmpty();
    }

    /** Scans the whole base package (main and test classes), interfaces included. */
    private static List<Class<?>> scan(TypeFilter... includes) {
        var scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
                return true;
            }
        };
        for (TypeFilter f : includes) {
            scanner.addIncludeFilter(f);
        }
        List<Class<?>> out = new ArrayList<>();
        for (BeanDefinition bd : scanner.findCandidateComponents(BASE)) {
            try {
                out.add(Class.forName(bd.getBeanClassName()));
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
        }
        return out;
    }
}

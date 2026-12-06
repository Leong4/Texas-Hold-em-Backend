/*
 * SPDX-License-Identifier: Apache-2.0
 * Adapter behavior is based on Knife4j 4.5.0 public APIs and the behavior of
 * its Knife4jOpenApiCustomizer / Knife4jAutoConfiguration. Attribution and license:
 * META-INF/licenses/knife4j-adapter-NOTICE.txt and knife4j-adapter-APACHE-2.0.txt.
 */
package co.yixiang.yshop.framework.swagger.config;

import com.github.xiaoymin.knife4j.annotations.ApiSupport;
import com.github.xiaoymin.knife4j.core.conf.ExtensionsConstants;
import com.github.xiaoymin.knife4j.core.conf.GlobalConstants;
import com.github.xiaoymin.knife4j.spring.configuration.Knife4jAutoConfiguration;
import com.github.xiaoymin.knife4j.spring.configuration.Knife4jProperties;
import com.github.xiaoymin.knife4j.spring.configuration.Knife4jSetting;
import com.github.xiaoymin.knife4j.spring.extension.Knife4jOpenApiCustomizer;
import com.github.xiaoymin.knife4j.spring.extension.OpenApiExtensionResolver;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.models.OpenAPI;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.CollectionUtils;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.lang.annotation.Annotation;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Boot 4 / Springdoc 3 adapter for Knife4j 4.5.0.
 *
 * The vendor customizer is not invoked because its bytecode links against
 * SpringDocConfigProperties.getGroupConfigs(): List, while Springdoc 3.2 returns Set.
 */
@AutoConfiguration(before = Knife4jAutoConfiguration.class)
@ConditionalOnClass({
        Knife4jOpenApiCustomizer.class,
        SpringDocConfigProperties.class,
        CorsFilter.class
})
@ConditionalOnProperty(name = "knife4j.enable", havingValue = "true")
public class YshopKnife4jBoot4AutoConfiguration {

    /**
     * Registers an assignable vendor customizer bean before Knife4j's own
     * ConditionalOnMissingBean method, so the vendor method backs off.
     */
    @Bean
    @ConditionalOnMissingBean(Knife4jOpenApiCustomizer.class)
    public Knife4jOpenApiCustomizer knife4jOpenApiCustomizer(
            Knife4jProperties knife4jProperties,
            SpringDocConfigProperties springDocConfigProperties) {
        return new SpringdocSetCompatibleKnife4jOpenApiCustomizer(knife4jProperties, springDocConfigProperties);
    }

    /**
     * Mirrors Knife4j's own switch and missing-bean condition. Use the existing
     * Yshop allowed-origin-pattern policy so credentials do not pair with the
     * invalid allowedOrigins=["*"] setting from Knife4j 4.5.0.
     */
    @Bean("knife4jCorsFilter")
    @ConditionalOnMissingBean(CorsFilter.class)
    @ConditionalOnProperty(name = "knife4j.cors", havingValue = "true")
    public CorsFilter knife4jCorsFilter() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowCredentials(true);
        configuration.addAllowedOriginPattern("*");
        configuration.addAllowedHeader("*");
        configuration.addAllowedMethod("*");
        configuration.setMaxAge(10_000L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return new CorsFilter(source);
    }

    /**
     * Reuses Knife4j's resolver and extension payload while adapting only the
     * Springdoc group-config collection API to Set.
     */
    private static final class SpringdocSetCompatibleKnife4jOpenApiCustomizer
            extends Knife4jOpenApiCustomizer {

        private final Knife4jProperties knife4jProperties;
        private final SpringDocConfigProperties springDocConfigProperties;

        private SpringdocSetCompatibleKnife4jOpenApiCustomizer(
                Knife4jProperties knife4jProperties,
                SpringDocConfigProperties springDocConfigProperties) {
            super(knife4jProperties, springDocConfigProperties);
            this.knife4jProperties = knife4jProperties;
            this.springDocConfigProperties = springDocConfigProperties;
        }

        @Override
        public void customise(OpenAPI openApi) {
            if (!knife4jProperties.isEnable()) {
                return;
            }

            Knife4jSetting setting = knife4jProperties.getSetting();
            OpenApiExtensionResolver resolver =
                    new OpenApiExtensionResolver(setting, knife4jProperties.getDocuments());
            resolver.start();

            Map<String, Object> extension = new HashMap<>();
            extension.put(GlobalConstants.EXTENSION_OPEN_SETTING_NAME, setting);
            extension.put(GlobalConstants.EXTENSION_OPEN_MARKDOWN_NAME, resolver.getMarkdownFiles());
            openApi.addExtension(GlobalConstants.EXTENSION_OPEN_API_NAME, extension);

            addOrderExtension(openApi);
        }

        private void addOrderExtension(OpenAPI openApi) {
            Set<SpringDocConfigProperties.GroupConfig> groupConfigs =
                    springDocConfigProperties.getGroupConfigs();
            if (CollectionUtils.isEmpty(groupConfigs)) {
                return;
            }

            Set<String> packagesToScan = groupConfigs.stream()
                    .map(SpringDocConfigProperties.GroupConfig::getPackagesToScan)
                    .filter(packages -> !CollectionUtils.isEmpty(packages))
                    .flatMap(List::stream)
                    .collect(Collectors.toSet());
            if (CollectionUtils.isEmpty(packagesToScan)) {
                return;
            }

            Set<Class<?>> controllers = packagesToScan.stream()
                    .map(packageName -> scanPackageByAnnotation(packageName, RestController.class))
                    .flatMap(Set::stream)
                    .filter(controller -> controller.isAnnotationPresent(ApiSupport.class))
                    .collect(Collectors.toSet());
            if (controllers.isEmpty() || openApi.getTags() == null) {
                return;
            }

            Map<String, Integer> tagOrders = new HashMap<>();
            for (Class<?> controller : controllers) {
                Tag tag = getTag(controller);
                if (tag != null) {
                    ApiSupport apiSupport = controller.getAnnotation(ApiSupport.class);
                    tagOrders.putIfAbsent(tag.name(), apiSupport.order());
                }
            }
            openApi.getTags().forEach(tag -> {
                Integer order = tagOrders.get(tag.getName());
                if (order != null) {
                    tag.addExtension(ExtensionsConstants.EXTENSION_ORDER, order);
                }
            });
        }

        private static Set<Class<?>> scanPackageByAnnotation(
                String packageName,
                Class<? extends Annotation> annotationClass) {
            ClassPathScanningCandidateComponentProvider scanner =
                    new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter(new AnnotationTypeFilter(annotationClass));

            Set<Class<?>> classes = new HashSet<>();
            for (BeanDefinition beanDefinition : scanner.findCandidateComponents(packageName)) {
                String className = beanDefinition.getBeanClassName();
                if (className == null) {
                    continue;
                }
                try {
                    classes.add(Class.forName(className));
                } catch (ClassNotFoundException ignored) {
                    // Keep the vendor behavior: a missing scan candidate is skipped.
                }
            }
            return classes;
        }

        private static Tag getTag(Class<?> controller) {
            Tag tag = controller.getAnnotation(Tag.class);
            if (tag != null) {
                return tag;
            }
            for (Class<?> controllerInterface : controller.getInterfaces()) {
                Tag interfaceTag = controllerInterface.getAnnotation(Tag.class);
                if (Objects.nonNull(interfaceTag)) {
                    return interfaceTag;
                }
            }
            return null;
        }
    }
}

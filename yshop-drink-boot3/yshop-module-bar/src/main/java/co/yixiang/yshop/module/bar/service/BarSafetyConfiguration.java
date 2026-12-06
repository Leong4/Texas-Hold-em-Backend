package co.yixiang.yshop.module.bar.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import java.util.Arrays;
import java.util.Set;

@Component
@org.springframework.context.annotation.Lazy(false)
@RequiredArgsConstructor
public class BarSafetyConfiguration implements SmartInitializingSingleton {
    private final Environment environment;
    @Override public void afterSingletonsInstantiated(){
        boolean local=Arrays.asList(environment.getActiveProfiles()).contains("local");
        boolean mock=environment.getProperty("yshop.security.mock-enable",Boolean.class,false);
        String address=environment.getProperty("server.address","");
        if(mock && (!local || !Set.of("127.0.0.1","::1","localhost").contains(address)))
            throw new IllegalStateException("bar mock authentication requires local profile and loopback server.address");
        String secret=environment.getProperty("yshop.bar.qr-secret","");
        if(!local && (secret.length()<32 || secret.equals("bar-qr-secret-dev")))
            throw new IllegalStateException("configure a private yshop.bar.qr-secret of at least 32 characters");
    }
}

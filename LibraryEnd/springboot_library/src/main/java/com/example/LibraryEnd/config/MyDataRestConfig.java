package com.example.LibraryEnd.config;

import com.example.LibraryEnd.entity.Book;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.rest.core.config.RepositoryRestConfiguration;
import org.springframework.data.rest.webmvc.config.RepositoryRestConfigurer;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.config.annotation.CorsRegistry;

@Configuration
public class MyDataRestConfig implements RepositoryRestConfigurer {

    @Override
    public void configureRepositoryRestConfiguration(RepositoryRestConfiguration config, CorsRegistry cors) {
        config.disableDefaultExposure();
        config.setMaxPageSize(50);
        config.exposeIdsFor(Book.class);
        HttpMethod[] writes = {HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE};
        config.getExposureConfiguration()
                .forDomainType(Book.class)
                .withItemExposure((metadata, methods) -> methods.disable(writes))
                .withCollectionExposure((metadata, methods) -> methods.disable(writes));
    }
}

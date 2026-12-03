package com.jjx.engineering.printing.film;

import org.springframework.context.annotation.*;

@Configuration
public class StyleDisableImpactConfiguration {
    @Bean
    DisableImpactProvider copyImpact(FilmQuery query) {
        return new ReadonlyStyleDisableImpactProvider("FILM_COPY", "实体片", query);
    }

    @Bean
    DisableImpactProvider plateImpact(FilmQuery query) {
        return new ReadonlyStyleDisableImpactProvider("SCREEN_PLATE", "网版", query);
    }

    @Bean
    DisableImpactProvider specImpact(FilmQuery query) {
        return new ReadonlyStyleDisableImpactProvider("SPEC_VERSION", "规范版本", query);
    }
}

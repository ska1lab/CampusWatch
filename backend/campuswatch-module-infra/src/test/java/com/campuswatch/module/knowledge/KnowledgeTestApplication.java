package com.campuswatch.module.knowledge;

import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(
        scanBasePackages = {
            "com.campuswatch.module.knowledge.controller",
            "com.campuswatch.module.file.controller"
        })
public class KnowledgeTestApplication {}

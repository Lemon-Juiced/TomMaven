# TomMaven
TomMaven is a lightweight Maven frontend for Tomcat. 
It provides a web interface to view your Maven repository.

## Features
- Browse folders/files under the detected project root (`pom.xml` location)
- Preview file contents from the browser UI
- Copy a ready-to-paste `<dependency>` block for another project's `pom.xml`
- Use `config.json` to control page title and favicon

## Quick run
1. Build the WAR:
    ```bash
    mvn clean package
    ```
2. Deploy `target/TomMaven.war` to your servlet container (for example, Tomcat).
3. Open the app context root (for example, `http://localhost:8080/TomMaven/`).

## Config format
`src/main/resources/config.json`

```json
{
  "title": "TomMaven",
  "icon": "src/main/resources/tommaven_icon.png",
  "description": "A lightweight Maven frontend using Tomcat.",
  "tomcatPath": "C:\Program Files\Apache Software Foundation\Tomcat 9.0",
  "repoSubdir": "repository"
}
```

`repoSubdir` is resolved under Tomcat base and cannot escape above it.


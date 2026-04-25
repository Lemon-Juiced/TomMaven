import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Renders a browseable Maven repository view and a dependency snippet.
 */
public class MavenBrowserServlet extends HttpServlet {
    private static final String DEFAULT_TITLE = "TomMaven";
    private static final String DEFAULT_DESCRIPTION = "A lightweight Maven frontend using Tomcat.";
    private static final String DEFAULT_REPO_SUBDIR = "repository";
    private static final String ICON_ENDPOINT = "/config/icon";
    private static final int MAX_PREVIEW_LINES = 300;
    private static final int MAX_PREVIEW_CHARS = 25000;

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        AppConfig appConfig = loadConfig();
        RepoResolution resolution = resolveRepositoryRoot(appConfig);
        File root = resolution.root;

        if (root == null || !root.exists() || !root.isDirectory()) {
            String warning = "Repository root not found: "
                    + (root == null ? "(null)" : root.getAbsolutePath())
                    + ". Set config.json repoSubdir/tomcatPath to a valid folder under Tomcat.";
            forwardWithWarning(request, response, appConfig, root, warning);
            return;
        }

        String requestedPath = normalizePath(request.getParameter("path"));
        File target = resolveWithinRoot(root, requestedPath);
        if (target == null || !target.exists()) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND, "Path not found");
            return;
        }

        request.setAttribute("title", appConfig.title);
        request.setAttribute("icon", resolveIconHref(request, appConfig.icon));
        request.setAttribute("description", appConfig.description);
        request.setAttribute("repoLocation", root.getAbsolutePath());
        request.setAttribute("repoWarning", resolution.warning);

        request.setAttribute("rootName", root.getName());
        request.setAttribute("currentPath", toRelativePath(root, target));
        request.setAttribute("parentPath", computeParentPath(root, target));
        request.setAttribute("breadcrumbs", buildBreadcrumbs(root, target));
        request.setAttribute("entries", target.isDirectory() ? listEntries(root, target) : Collections.emptyList());
        request.setAttribute("selectedFile", target.isFile() ? toRelativePath(root, target) : "");
        request.setAttribute("fileContent", target.isFile() ? readPreviewOrMessage(target) : "");
        Coordinates coords = inferCoordinates(root, target);
        request.setAttribute("dependencySnippet", buildDependencySnippet(coords));
        request.setAttribute("dependencyCopyEnabled", coords != null);

        request.getRequestDispatcher("/index.jsp").forward(request, response);
    }

    private void forwardWithWarning(HttpServletRequest request, HttpServletResponse response, AppConfig appConfig, File root, String warning) throws ServletException, IOException {
        request.setAttribute("title", appConfig.title);
        request.setAttribute("icon", resolveIconHref(request, appConfig.icon));
        request.setAttribute("description", appConfig.description);
        request.setAttribute("repoLocation", root == null ? "" : root.getAbsolutePath());
        request.setAttribute("repoWarning", warning);

        request.setAttribute("rootName", root == null ? "repository" : root.getName());
        request.setAttribute("currentPath", "");
        request.setAttribute("parentPath", "");
        request.setAttribute("breadcrumbs", Collections.emptyList());
        request.setAttribute("entries", Collections.emptyList());
        request.setAttribute("selectedFile", "");
        request.setAttribute("fileContent", "");
        request.setAttribute("dependencySnippet", "<!-- Repository path is not available yet -->");
        request.setAttribute("dependencyCopyEnabled", Boolean.FALSE);

        request.getRequestDispatcher("/index.jsp").forward(request, response);
    }

    private RepoResolution resolveRepositoryRoot(AppConfig config) {
        File tomcatBase = resolveTomcatBase(config.tomcatPath);

        String configuredRepo = firstNonBlank(config.repoSubdir, config.repoPath, DEFAULT_REPO_SUBDIR);
        if (configuredRepo == null) {
            configuredRepo = DEFAULT_REPO_SUBDIR;
        }
        File requestedRepo = new File(configuredRepo);
        if (!requestedRepo.isAbsolute()) {
            requestedRepo = new File(tomcatBase, configuredRepo);
        }

        File safeRepo = canonicalOrNull(requestedRepo);
        File safeTomcatBase = canonicalOrNull(tomcatBase);
        if (safeRepo == null || safeTomcatBase == null) {
            return new RepoResolution(new File(tomcatBase, DEFAULT_REPO_SUBDIR), "Unable to resolve configured repository path. Using default.");
        }

        if (!isWithin(safeTomcatBase, safeRepo)) {
            File fallback = new File(safeTomcatBase, DEFAULT_REPO_SUBDIR);
            return new RepoResolution(fallback, "Configured repository path is outside Tomcat base. Using default repository folder.");
        }

        return new RepoResolution(safeRepo, "");
    }

    private File resolveTomcatBase(String configuredTomcatPath) {
        String basePath = firstNonBlank(
                configuredTomcatPath,
                System.getProperty("catalina.base"),
                System.getProperty("catalina.home"),
                getServletContext().getRealPath("/"),
                System.getProperty("user.dir")
        );

        File tomcatBase = basePath == null ? new File(".") : new File(basePath.trim());
        File canonical = canonicalOrNull(tomcatBase);
        return canonical == null ? tomcatBase : canonical;
    }

    private static File canonicalOrNull(File file) {
        try {
            return file.getCanonicalFile();
        } catch (IOException ex) {
            return null;
        }
    }

    private static boolean isWithin(File root, File candidate) {
        String rootPath = root.getPath();
        String candidatePath = candidate.getPath();
        return candidatePath.equals(rootPath) || candidatePath.startsWith(rootPath + File.separator);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }

    private static File resolveWithinRoot(File root, String relativePath) throws IOException {
        File target = relativePath.isEmpty() ? root : new File(root, relativePath);
        File canonicalRoot = root.getCanonicalFile();
        File canonicalTarget = target.getCanonicalFile();

        String rootPath = canonicalRoot.getPath();
        String targetPath = canonicalTarget.getPath();
        if (targetPath.equals(rootPath)) {
            return canonicalTarget;
        }

        if (targetPath.startsWith(rootPath + File.separator)) {
            return canonicalTarget;
        }

        return null;
    }

    private static String normalizePath(String path) {
        if (path == null || path.trim().isEmpty()) {
            return "";
        }

        String normalized = path.trim().replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }

        return normalized;
    }

    private static String toRelativePath(File root, File target) {
        String rootPath = root.getAbsolutePath().replace('\\', '/');
        String targetPath = target.getAbsolutePath().replace('\\', '/');
        if (targetPath.equals(rootPath)) {
            return "";
        }

        String prefix = rootPath.endsWith("/") ? rootPath : rootPath + "/";
        if (!targetPath.startsWith(prefix)) {
            return "";
        }

        return targetPath.substring(prefix.length());
    }

    private static String computeParentPath(File root, File target) {
        String current = toRelativePath(root, target);
        if (current.isEmpty()) {
            return "";
        }

        int idx = current.lastIndexOf('/');
        if (idx < 0) {
            return "";
        }

        return current.substring(0, idx);
    }

    private static List<Map<String, String>> buildBreadcrumbs(File root, File target) {
        List<Map<String, String>> breadcrumbs = new ArrayList<Map<String, String>>();
        breadcrumbs.add(crumb(root.getName(), ""));

        String current = toRelativePath(root, target);
        if (current.isEmpty()) {
            return breadcrumbs;
        }

        String[] parts = current.split("/");
        StringBuilder runningPath = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                runningPath.append('/');
            }
            runningPath.append(parts[i]);
            breadcrumbs.add(crumb(parts[i], runningPath.toString()));
        }

        return breadcrumbs;
    }

    private static Map<String, String> crumb(String name, String path) {
        Map<String, String> item = new HashMap<String, String>();
        item.put("name", name);
        item.put("path", path);
        return item;
    }

    private static List<Map<String, Object>> listEntries(File root, File directory) {
        File[] files = directory.listFiles();
        List<Map<String, Object>> entries = new ArrayList<Map<String, Object>>();
        if (files == null) {
            return entries;
        }

        for (File file : files) {
            String relative = toRelativePath(root, file);
            Coordinates coords = inferCoordinates(root, file);
            boolean copyEnabled = coords != null;
            String dependencySnippet = buildDependencySnippet(coords);
            entries.add(entry(file.getName(), relative, file.isDirectory(), file.length(), copyEnabled, dependencySnippet));
        }

        Collections.sort(entries, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> left, Map<String, Object> right) {
                boolean leftDir = (Boolean) left.get("directory");
                boolean rightDir = (Boolean) right.get("directory");
                if (leftDir != rightDir) {
                    return leftDir ? -1 : 1;
                }
                String leftName = (String) left.get("name");
                String rightName = (String) right.get("name");
                return leftName.compareToIgnoreCase(rightName);
            }
        });

        return entries;
    }

    private static Map<String, Object> entry(String name, String path, boolean directory, long size, boolean dependencyCopyEnabled, String dependencySnippet) {
        Map<String, Object> item = new HashMap<String, Object>();
        item.put("name", name);
        item.put("path", path);
        item.put("directory", directory);
        item.put("size", size);
        item.put("dependencyCopyEnabled", dependencyCopyEnabled);
        item.put("dependencySnippet", dependencySnippet);
        return item;
    }

    private static String readPreviewOrMessage(File target) {
        String name = target.getName().toLowerCase();
        if (name.endsWith(".jar") || name.endsWith(".zip") || name.endsWith(".class") || name.endsWith(".war") || name.endsWith(".ear")) {
            return "Binary file preview is disabled. Use the row copy button for .jar dependencies.";
        }
        return readPreview(target);
    }

    private static String readPreview(File target) {
        StringBuilder builder = new StringBuilder();
        int totalChars = 0;
        int lineCount = 0;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineCount++;
                if (lineCount > MAX_PREVIEW_LINES) {
                    builder.append("\n... preview truncated by line limit ...");
                    break;
                }

                totalChars += line.length();
                if (totalChars > MAX_PREVIEW_CHARS) {
                    builder.append("\n... preview truncated by character limit ...");
                    break;
                }

                builder.append(line).append('\n');
            }
        } catch (IOException ex) {
            return "Unable to preview file: " + ex.getMessage();
        }

        return builder.toString();
    }

    private AppConfig loadConfig() throws ServletException {
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream("config.json")) {
            if (inputStream == null) {
                return new AppConfig(DEFAULT_TITLE, "", DEFAULT_DESCRIPTION, "", "", "");
            }

            try (Reader reader = new InputStreamReader(inputStream, StandardCharsets.UTF_8)) {
                JsonObject config = JsonParser.parseReader(reader).getAsJsonObject();
                String title = config.has("title") ? config.get("title").getAsString() : DEFAULT_TITLE;
                String icon = config.has("icon") ? config.get("icon").getAsString() : "";
                String description = config.has("description") ? config.get("description").getAsString() : DEFAULT_DESCRIPTION;
                String tomcatPath = config.has("tomcatPath") ? config.get("tomcatPath").getAsString() : "";
                String repoSubdir = config.has("repoSubdir") ? config.get("repoSubdir").getAsString() : "";
                String repoPath = config.has("repoPath") ? config.get("repoPath").getAsString() : "";
                return new AppConfig(title, icon, description, tomcatPath, repoSubdir, repoPath);
            }
        } catch (Exception ex) {
            throw new ServletException("Failed to load config.json", ex);
        }
    }

    private String resolveIconHref(HttpServletRequest request, String icon) {
        if (icon == null || icon.isEmpty()) {
            return "";
        }

        if (isExternalUrl(icon)) {
            return icon;
        }

        if (extractClasspathResource(icon) != null) {
            return request.getContextPath() + ICON_ENDPOINT;
        }

        if (icon.startsWith("/")) {
            return request.getContextPath() + icon;
        }

        return request.getContextPath() + "/" + icon;
    }

    private static boolean isExternalUrl(String value) {
        return value.startsWith("http://") || value.startsWith("https://") || value.startsWith("data:");
    }

    private static String extractClasspathResource(String value) {
        if (value == null || value.isEmpty() || isExternalUrl(value)) {
            return null;
        }

        String normalized = value.trim().replace('\\', '/');

        if (normalized.startsWith("classpath:")) {
            normalized = normalized.substring("classpath:".length());
        }

        if (normalized.startsWith("src/main/resources/")) {
            normalized = normalized.substring("src/main/resources/".length());
        }

        if (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }

        if (normalized.isEmpty()) {
            return null;
        }

        if (value.startsWith("classpath:") || value.startsWith("src/main/resources/") || value.startsWith("/src/main/resources/")) {
            return normalized;
        }

        return null;
    }

    private static String buildDependencySnippet(Coordinates coords) {
        if (coords == null || isBlank(coords.groupId) || isBlank(coords.artifactId) || isBlank(coords.version)) {
            return "<!-- Select a .jar file to generate dependency XML -->";
        }

        StringBuilder snippet = new StringBuilder();
        snippet.append("<dependency>\n");
        snippet.append("  <groupId>").append(coords.groupId).append("</groupId>\n");
        snippet.append("  <artifactId>").append(coords.artifactId).append("</artifactId>\n");
        snippet.append("  <version>").append(coords.version).append("</version>\n");

        if (!isBlank(coords.packaging) && !"jar".equals(coords.packaging)) {
            snippet.append("  <type>").append(coords.packaging).append("</type>\n");
        }

        if (!isBlank(coords.classifier)) {
            snippet.append("  <classifier>").append(coords.classifier).append("</classifier>\n");
        }

        snippet.append("</dependency>");
        return snippet.toString();
    }

    private static Coordinates inferCoordinates(File root, File target) {
        String relativePath = toRelativePath(root, target);
        if (relativePath.isEmpty()) {
            return null;
        }

        if (!target.isFile()) {
            return null;
        }

        String[] parts = relativePath.split("/");
        String fileName = parts[parts.length - 1];
        int extIdx = fileName.lastIndexOf('.');
        if (extIdx <= 0 || extIdx == fileName.length() - 1) {
            return null;
        }

        String packaging = fileName.substring(extIdx + 1);
        if (!"jar".equalsIgnoreCase(packaging)) {
            return null;
        }
        String baseName = fileName.substring(0, extIdx);

        if (parts.length < 4) {
            String[] artifactVersion = splitArtifactVersion(baseName);
            if (artifactVersion == null) {
                return null;
            }

            String artifactId = artifactVersion[0];
            String version = artifactVersion[1];
            String groupId = parts.length > 1 ? join(parts, parts.length - 1) : "local";
            String classifier = extractClassifier(baseName, artifactId, version);
            return new Coordinates(groupId, artifactId, version, packaging, classifier);
        }

        String version = parts[parts.length - 2];
        String artifactId = parts[parts.length - 3];
        String groupId = join(parts, parts.length - 3);

        String classifier = extractClassifier(baseName, artifactId, version);

        return new Coordinates(groupId, artifactId, version, packaging, classifier);
    }

    private static String extractClassifier(String baseName, String artifactId, String version) {
        String prefix = artifactId + "-" + version;
        if (baseName.startsWith(prefix + "-")) {
            return baseName.substring(prefix.length() + 1);
        }
        return "";
    }

    private static String[] splitArtifactVersion(String baseName) {
        String[] tokens = baseName.split("-");
        if (tokens.length < 2) {
            return null;
        }

        int versionStart = -1;
        for (int i = 1; i < tokens.length; i++) {
            if (looksLikeVersion(tokens[i])) {
                versionStart = i;
                break;
            }
        }

        if (versionStart <= 0) {
            return null;
        }

        String artifactId = joinTokens(tokens, 0, versionStart, "-");
        String version = joinTokens(tokens, versionStart, tokens.length, "-");
        if (isBlank(artifactId) || isBlank(version)) {
            return null;
        }

        return new String[] {artifactId, version};
    }

    private static String joinTokens(String[] tokens, int start, int endExclusive, String separator) {
        StringBuilder builder = new StringBuilder();
        for (int i = start; i < endExclusive; i++) {
            if (i > start) {
                builder.append(separator);
            }
            builder.append(tokens[i]);
        }
        return builder.toString();
    }

    private static boolean looksLikeVersion(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }

        for (int i = 0; i < value.length(); i++) {
            if (Character.isDigit(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String join(String[] parts, int endExclusive) {
        if (endExclusive <= 0) {
            return "";
        }

        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < endExclusive; i++) {
            if (i > 0) {
                builder.append('.');
            }
            builder.append(parts[i]);
        }
        return builder.toString();
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static class RepoResolution {
        private final File root;
        private final String warning;

        private RepoResolution(File root, String warning) {
            this.root = root;
            this.warning = warning;
        }
    }

    private static class AppConfig {
        private final String title;
        private final String icon;
        private final String description;
        private final String tomcatPath;
        private final String repoSubdir;
        private final String repoPath;

        private AppConfig(String title, String icon, String description, String tomcatPath, String repoSubdir, String repoPath) {
            this.title = title;
            this.icon = icon;
            this.description = description;
            this.tomcatPath = tomcatPath;
            this.repoSubdir = repoSubdir;
            this.repoPath = repoPath;
        }
    }

    private static class Coordinates {
        private final String groupId;
        private final String artifactId;
        private final String version;
        private final String packaging;
        private final String classifier;

        private Coordinates(String groupId, String artifactId, String version, String packaging, String classifier) {
            this.groupId = groupId;
            this.artifactId = artifactId;
            this.version = version;
            this.packaging = packaging;
            this.classifier = classifier;
        }
    }
}


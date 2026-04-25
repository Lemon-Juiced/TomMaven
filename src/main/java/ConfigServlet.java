import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

/**
 * Handles the customization for the TomMaven application.
 */
public class ConfigServlet extends HttpServlet {
	private static final String DEFAULT_TITLE = "TomMaven";
	private static final String DEFAULT_DESCRIPTION = "A lightweight Maven frontend using Tomcat.";
	private static final String ICON_ENDPOINT = "/config/icon";

	private String title = DEFAULT_TITLE;
	private String description = DEFAULT_DESCRIPTION;
	private String icon;
	private String iconResourcePath;

	@Override
	public void init() throws ServletException {
		try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream("config.json")) {
			if (inputStream == null) {
				return;
			}

			try (Reader reader = new InputStreamReader(inputStream, StandardCharsets.UTF_8)) {
				JsonObject config = JsonParser.parseReader(reader).getAsJsonObject();
				if (config.has("title")) {
					title = config.get("title").getAsString();
				}
				if (config.has("description")) {
					description = config.get("description").getAsString();
				}
				if (config.has("icon")) {
					icon = config.get("icon").getAsString();
					String configuredResource = extractClasspathResource(icon);
					if (configuredResource != null) {
						iconResourcePath = configuredResource;
					}
				}
			}
		} catch (Exception ex) {
			throw new ServletException("Failed to load config.json", ex);
		}
	}

	@Override
	protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
		String pathInfo = request.getPathInfo();
		if ("/icon".equals(pathInfo)) {
			serveIcon(response);
			return;
		}

		request.setAttribute("title", title);
		request.setAttribute("description", description);
		request.setAttribute("icon", resolveIconHref(request));
		request.getRequestDispatcher("/index.jsp").forward(request, response);
	}

	private String resolveIconHref(HttpServletRequest request) {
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

	private void serveIcon(HttpServletResponse response) throws IOException {
		if (iconResourcePath == null || iconResourcePath.isEmpty()) {
			response.sendError(HttpServletResponse.SC_NOT_FOUND);
			return;
		}

		try (InputStream iconStream = getClass().getClassLoader().getResourceAsStream(iconResourcePath)) {
			if (iconStream == null) {
				response.sendError(HttpServletResponse.SC_NOT_FOUND);
				return;
			}

			String mimeType = getServletContext().getMimeType(iconResourcePath);
			response.setContentType(mimeType != null ? mimeType : "application/octet-stream");
			byte[] buffer = new byte[8192];
			int bytesRead;
			while ((bytesRead = iconStream.read(buffer)) != -1) {
				response.getOutputStream().write(buffer, 0, bytesRead);
			}
		}
	}
}

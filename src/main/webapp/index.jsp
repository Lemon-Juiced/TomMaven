<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%
    if (request.getAttribute("title") == null) {
        response.sendRedirect(request.getContextPath() + "/browser");
        return;
    }
%>
<html lang="en">
    <head>
        <meta charset="utf-8">
        <meta http-equiv="X-UA-Compatible" content="IE=edge">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <link rel="stylesheet" href="${pageContext.request.contextPath}/style/darcula.css">

        <!-- Configurable Components -->
        <title>${title}</title>
        <link rel="icon" type="image/png" href="${icon}">
        <meta name="description" content="${description}">
    </head>
    <body>
        <%@ include file="/WEB-INF/jsp/file-browser.jspf" %>
    </body>
</html>

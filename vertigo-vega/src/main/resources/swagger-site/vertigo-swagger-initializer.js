function HideTopbarPlugin() {
	  // this plugin overrides the Topbar component to return nothing
	  return {
	    components: {
	      Topbar: function() { return null }
	    }
	  }
	}

	
window.onload = function() {
  // Begin Swagger UI call region	
  // the api of this application
  // Build a system
  const ui = SwaggerUIBundle({
    url: "../swaggerApi",
    dom_id: '#swagger-ui',
    deepLinking: true,
	validatorUrl: null,
	docExpansion: 'none',
	// sort apis by tag (className)
	operationsSorter:  'alpha',
    presets: [
      SwaggerUIBundle.presets.apis,
      SwaggerUIStandalonePreset
    ],
    plugins: [
      SwaggerUIBundle.plugins.DownloadUrl,
      HideTopbarPlugin
    ],
    layout: "StandaloneLayout"
  });
  // End Swagger UI call region

  window.ui = ui;
};

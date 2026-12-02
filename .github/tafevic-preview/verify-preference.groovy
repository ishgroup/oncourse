def releaseLibraries = new File(args[0]).listFiles().findAll { it.name.endsWith('.jar') }
    .collect { it.toURI().toURL() }
def compiledClasses = new File(args[1]).toURI().toURL()
def enumName = 'ish.oncourse.server.api.v1.model.PreferenceEnumDTO'

def readPreferences = { List<URL> classpath ->
    new URLClassLoader(classpath as URL[], ClassLoader.getPlatformClassLoader()).withCloseable { loader ->
        def preferenceEnum = loader.loadClass(enumName)
        def fromValue = preferenceEnum.getMethod('fromValue', String)
        preferenceEnum.enumConstants.collect { value ->
            assert fromValue.invoke(null, value.toString()).is(value)
            [value.name(), value.ordinal(), value.toString()]
        }
    }
}

def original = readPreferences(releaseLibraries)
def preview = readPreferences([compiledClasses] + releaseLibraries)
assert preview == original + [[
    'HTML_DASHBOARD_TODAY_VIEW', original.size(), 'html.dashboard.today.view'
]]

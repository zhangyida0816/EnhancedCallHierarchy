package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.*;
import com.intellij.ide.hierarchy.call.*;
import com.intellij.psi.*;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

/** Also runnable with only the SDK, without the plugin resource directory on the classpath. */
public class BaselineTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor() { return JAVA_8; }

    static String snapshot(HierarchyTreeStructure tree) {
        var children = tree.getChildElements(tree.getRootElement());
        assertEquals(1,children.length);
        var node = (CallHierarchyNodeDescriptor)children[0];
        node.update();
        var calls = ((PsiMethod)node.getEnclosingElement()).getBody().getStatements();
        StringBuilder result = new StringBuilder(node.getEnclosingElement().getName());
        for (var call : calls) {
            var ref = ((PsiMethodCallExpression)((PsiExpressionStatement)call).getExpression()).getMethodExpression();
            assertTrue(node.hasReference(ref));
            result.append("@").append(ref.getTextOffset());
        }
        assertTrue(node.canNavigate());
        return result + " " + node.getHighlightedText().getText();
    }

    public void testNativeOnly() {
        PsiClass c = myFixture.addClass("class Sample { int x; void f(){} void caller(){ f(); f(); } }");
        var m = c.getMethods()[0];
        var providers = LanguageCallHierarchy.INSTANCE.allForLanguage(m.getLanguage());
        System.out.println("Native baseline " + providers + " " + snapshot(new CallerMethodsTreeStructure(
                getProject(),m,HierarchyBrowserBaseEx.SCOPE_ALL)));
        if (Boolean.getBoolean("expectNativeOnly")) assertEquals(JavaCallHierarchyProvider.class,providers.getFirst().getClass());
    }
}

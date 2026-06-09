import ignore from 'ignore';
import type { ProviderInfo } from '~/types/model';
import type { Template } from '~/types/template';
import { STARTER_TEMPLATES } from './constants';

export interface StarterTemplateImportFile {
  path: string;
  content: string;
}

export interface StarterTemplateImport {
  artifact: {
    id: string;
    title: string;
    type: 'bundled';
  };
  files: StarterTemplateImportFile[];
  hiddenContext: string;
}

export const selectStarterTemplate = async (options: {
  message: string;
  model: string;
  provider: ProviderInfo;
}) => {
  const { message, model, provider } = options;
  const requestBody: {
    message: string;
    model: string;
    provider: { name: string };
  } = {
    message,
    model,
    provider: { name: provider.name },
  };

  const response = await fetch('/api/starter-templates/select', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(requestBody),
  });

  if (!response.ok) {
    throw new Error(`Starter template selection failed with status ${response.status}`);
  }

  const selection = (await response.json()) as Partial<{ template: string; title: string }>;

  if (typeof selection.template === 'string') {
    return {
      template: selection.template,
      title: typeof selection.title === 'string' ? selection.title : '',
    };
  }

  console.log('No template selected, using blank template');
  return {
    template: 'blank',
    title: '',
  };
};

const getGitHubRepoContent = async (repoName: string): Promise<{ name: string; path: string; content: string }[]> => {
  try {
    // Instead of directly fetching from GitHub, use our own API endpoint as a proxy
    const response = await fetch(`/api/github-template?repo=${encodeURIComponent(repoName)}`);

    if (!response.ok) {
      throw new Error(`HTTP error! status: ${response.status}`);
    }

    // Our API will return the files in the format we need
    const files = (await response.json()) as any;

    return files;
  } catch (error) {
    console.error('Error fetching release contents:', error);
    throw error;
  }
};

/**
 * 生成稳定的 artifact id，避免同一会话重复导入时复用旧 artifact。
 */
const createStarterTemplateArtifactId = (templateName: string) =>
  `starter-template-${templateName.toLowerCase().replace(/[^a-z0-9]+/gi, '-')}-${Date.now()}`;

/**
 * 组装模板导入后的隐藏上下文，仅保留约束与续接说明，不再暴露文件正文。
 */
const buildStarterTemplateHiddenContext = (options: {
  templatePromptContent?: string;
  readonlyFiles: string[];
}) => {
  const { templatePromptContent, readonlyFiles } = options;
  let userMessage = ``;

  if (templatePromptContent) {
    userMessage = `
TEMPLATE INSTRUCTIONS:
${templatePromptContent}

---
`;
  }

  if (readonlyFiles.length > 0) {
    userMessage += `
STRICT FILE ACCESS RULES - READ CAREFULLY:

The following files are READ-ONLY and must never be modified:
${readonlyFiles.map((filePath) => `- ${filePath}`).join('\n')}

Permitted actions:
✓ Import these files as dependencies
✓ Read from these files
✓ Reference these files

Strictly forbidden actions:
❌ Modify any content within these files
❌ Delete these files
❌ Rename these files
❌ Move these files
❌ Create new versions of these files
❌ Suggest changes to these files

Any attempt to modify these protected files will result in immediate termination of the operation.

If you need to make changes to functionality, create new files instead of modifying the protected ones listed above.
---
`;
  }

  return `${userMessage}
---
template import is done, and you can now use the imported files,
edit only the files that need to be changed, and you can create new files as needed.
NO NOT EDIT/WRITE ANY FILES THAT ALREADY EXIST IN THE PROJECT AND DOES NOT NEED TO BE MODIFIED
---
Now that the Template is imported please continue with my original request

IMPORTANT: Dont Forget to install the dependencies before running the app by using \`npm install && npm run dev\`
`;
};

/**
 * 拉取 starter template 并返回结构化导入数据，供前端复用现有 bundled Artifact UI。
 */
export async function getTemplates(templateName: string, title?: string): Promise<StarterTemplateImport | null> {
  const template = STARTER_TEMPLATES.find((t) => t.name == templateName);

  if (!template) {
    return null;
  }

  const githubRepo = template.githubRepo;
  const files = await getGitHubRepoContent(githubRepo);

  let filteredFiles = files;

  /*
   * ignoring common unwanted files
   * exclude    .git
   */
  filteredFiles = filteredFiles.filter((x) => x.path.startsWith('.git') == false);

  /*
   * exclude    lock files
   * WE NOW INCLUDE LOCK FILES FOR IMPROVED INSTALL TIMES
   */
  {
    /*
     *const comminLockFiles = ['package-lock.json', 'yarn.lock', 'pnpm-lock.yaml'];
     *filteredFiles = filteredFiles.filter((x) => comminLockFiles.includes(x.name) == false);
     */
  }

  // exclude    .bolt
  filteredFiles = filteredFiles.filter((x) => x.path.startsWith('.bolt') == false);

  // check for ignore file in .bolt folder
  const templateIgnoreFile = files.find((x) => x.path.startsWith('.bolt') && x.name == 'ignore');

  const filesToImport = {
    files: filteredFiles,
    ignoreFile: [] as typeof filteredFiles,
  };

  if (templateIgnoreFile) {
    // redacting files specified in ignore file
    const ignorepatterns = templateIgnoreFile.content.split('\n').map((x) => x.trim());
    const ig = ignore().add(ignorepatterns);

    // filteredFiles = filteredFiles.filter(x => !ig.ignores(x.path))
    const ignoredFiles = filteredFiles.filter((x) => ig.ignores(x.path));

    filesToImport.files = filteredFiles;
    filesToImport.ignoreFile = ignoredFiles;
  }

  const templatePromptFile = files.filter((x) => x.path.startsWith('.bolt')).find((x) => x.name == 'prompt');

  return {
    artifact: {
      id: createStarterTemplateArtifactId(template.name),
      title: title || 'Create initial files',
      type: 'bundled',
    },
    files: filesToImport.files.map((file) => ({
      path: file.path,
      content: file.content,
    })),
    hiddenContext: buildStarterTemplateHiddenContext({
      templatePromptContent: templatePromptFile?.content,
      readonlyFiles: filesToImport.ignoreFile.map((file) => file.path),
    }),
  };
}

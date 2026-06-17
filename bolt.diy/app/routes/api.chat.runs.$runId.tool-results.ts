import { type ActionFunctionArgs } from '@remix-run/cloudflare';

export async function action({ request, params, context }: ActionFunctionArgs) {
  const runId = params.runId;

  if (!runId) {
    return Response.json({ error: 'runId is required' }, { status: 400 });
  }
  return Response.json(
    {
      code: 'TOOL_RESULTS_DISABLED',
      message: 'Legacy tool-results route is disabled. Tool RPC is the only supported tool return channel.',
      runId,
    },
    {
      status: 410,
      statusText: 'Gone',
    },
  );
}

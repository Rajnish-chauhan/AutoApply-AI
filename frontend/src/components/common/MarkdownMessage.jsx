import { Fragment } from 'react';

function createInlineRegex() {
  return /`([^`]+)`|\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)|(https?:\/\/[^\s<>)"']+)|\*\*(?!\s)([^\n]+?)(?<!\s)\*\*|__(?!\s)([^\n]+?)(?<!\s)__|~~([^\n]+?)~~|\*(?!\s)([^*\n]+?)(?<!\s)\*/g;
}

function cleanPlainSegment(segment) {
  return segment.replace(/\*\*/g, '');
}

function renderInline(text, keyPrefix, depth = 0) {
  if (!text) return null;
  if (depth >= 3) return cleanPlainSegment(text);

  const regex = createInlineRegex();
  const nodes = [];
  let lastIndex = 0;
  let tokenIdx = 0;
  let match;

  while ((match = regex.exec(text)) !== null) {
    if (match[0].length === 0) {
      regex.lastIndex += 1;
      continue;
    }

    if (match.index > lastIndex) {
      nodes.push(
        <Fragment key={`${keyPrefix}-t-${tokenIdx++}`}>
          {cleanPlainSegment(text.slice(lastIndex, match.index))}
        </Fragment>,
      );
    }

    const [
      ,
      codeText,
      linkLabel,
      linkUrl,
      bareUrl,
      boldStar,
      boldUnder,
      strikeText,
      italicStar,
    ] = match;

    if (codeText !== undefined) {
      nodes.push(
        <code
          key={`${keyPrefix}-c-${tokenIdx++}`}
          className="rounded bg-zinc-100 px-1.5 py-0.5 font-mono text-[12px] text-zinc-900 border border-zinc-200 dark:bg-zinc-800/90 dark:text-zinc-100 dark:border-zinc-700/60"
        >
          {codeText}
        </code>,
      );
    } else if (linkUrl !== undefined) {
      nodes.push(
        <a
          key={`${keyPrefix}-a-${tokenIdx++}`}
          href={linkUrl}
          target="_blank"
          rel="noreferrer"
          className="text-sky-600 dark:text-sky-400 underline underline-offset-2 hover:text-sky-500 dark:hover:text-sky-300 [overflow-wrap:anywhere]"
        >
          {renderInline(linkLabel, `${keyPrefix}-al-${tokenIdx}`, depth + 1)}
        </a>,
      );
    } else if (bareUrl !== undefined) {
      const urlClean = bareUrl.replace(/[.,;:!?)]+$/, '');
      const trailing = bareUrl.slice(urlClean.length);
      nodes.push(
        <Fragment key={`${keyPrefix}-u-${tokenIdx++}`}>
          <a
            href={urlClean}
            target="_blank"
            rel="noreferrer"
            className="text-sky-600 dark:text-sky-400 underline underline-offset-2 hover:text-sky-500 dark:hover:text-sky-300 [overflow-wrap:anywhere]"
          >
            {urlClean}
          </a>
          {trailing}
        </Fragment>,
      );
    } else if (boldStar !== undefined || boldUnder !== undefined) {
      const inner = boldStar ?? boldUnder;
      nodes.push(
        <strong key={`${keyPrefix}-b-${tokenIdx++}`} className="font-semibold text-zinc-950 dark:text-zinc-50">
          {renderInline(inner, `${keyPrefix}-bi-${tokenIdx}`, depth + 1)}
        </strong>,
      );
    } else if (strikeText !== undefined) {
      nodes.push(
        <del key={`${keyPrefix}-s-${tokenIdx++}`} className="line-through text-zinc-500 dark:text-zinc-400">
          {renderInline(strikeText, `${keyPrefix}-si-${tokenIdx}`, depth + 1)}
        </del>,
      );
    } else if (italicStar !== undefined) {
      nodes.push(
        <em key={`${keyPrefix}-i-${tokenIdx++}`} className="italic text-zinc-900 dark:text-zinc-100">
          {renderInline(italicStar, `${keyPrefix}-ii-${tokenIdx}`, depth + 1)}
        </em>,
      );
    }

    lastIndex = match.index + match[0].length;
  }

  if (lastIndex < text.length) {
    nodes.push(
      <Fragment key={`${keyPrefix}-e-${tokenIdx}`}>
        {cleanPlainSegment(text.slice(lastIndex))}
      </Fragment>,
    );
  }

  return nodes;
}

function isBlockBoundary(trimmed) {
  return (
    !trimmed ||
    /^(#{1,6})\s+/.test(trimmed) ||
    /^(\*{3,}|-{3,}|_{3,})$/.test(trimmed) ||
    /^[-*•]\s+/.test(trimmed) ||
    /^\d+\.\s+/.test(trimmed) ||
    trimmed.startsWith('>')
  );
}

function renderMarkdownBlocks(chunk, chunkKey) {
  const lines = chunk.split('\n');
  const blocks = [];
  let i = 0;

  while (i < lines.length) {
    const startIdx = i;
    const trimmed = lines[i].trim();

    if (!trimmed) {
      i++;
      continue;
    }

    const headingMatch = trimmed.match(/^(#{1,6})\s+(.+)$/);
    if (headingMatch) {
      const level = headingMatch[1].length;
      const cls =
        level === 1
          ? 'text-base font-semibold text-zinc-950 dark:text-zinc-50 mt-1'
          : level === 2
            ? 'text-sm font-semibold text-zinc-950 dark:text-zinc-50 mt-1'
            : 'text-sm font-medium text-zinc-900 dark:text-zinc-100 mt-0.5';
      blocks.push(
        <div key={`${chunkKey}-h-${i}`} className={cls}>
          {renderInline(headingMatch[2], `${chunkKey}-hi-${i}`)}
        </div>,
      );
      i++;
      continue;
    }

    if (/^(\*{3,}|-{3,}|_{3,})$/.test(trimmed)) {
      blocks.push(<hr key={`${chunkKey}-hr-${i}`} className="border-zinc-200 dark:border-zinc-800 my-1" />);
      i++;
      continue;
    }

    if (/^[-*•]\s+/.test(trimmed)) {
      const items = [];
      const start = i;
      while (i < lines.length && /^[-*•]\s+/.test(lines[i].trim())) {
        items.push(lines[i].trim().replace(/^[-*•]\s+/, ''));
        i++;
      }
      blocks.push(
        <ul key={`${chunkKey}-ul-${start}`} className="list-disc pl-5 space-y-1 text-zinc-800 dark:text-zinc-200">
          {items.map((item, idx) => (
            <li key={idx} className="leading-relaxed">
              {renderInline(item, `${chunkKey}-uli-${start}-${idx}`)}
            </li>
          ))}
        </ul>,
      );
      continue;
    }

    if (/^\d+\.\s+/.test(trimmed)) {
      const items = [];
      const start = i;
      while (i < lines.length && /^\d+\.\s+/.test(lines[i].trim())) {
        items.push(lines[i].trim().replace(/^\d+\.\s+/, ''));
        i++;
      }
      blocks.push(
        <ol key={`${chunkKey}-ol-${start}`} className="list-decimal pl-5 space-y-1 text-zinc-800 dark:text-zinc-200">
          {items.map((item, idx) => (
            <li key={idx} className="leading-relaxed">
              {renderInline(item, `${chunkKey}-oli-${start}-${idx}`)}
            </li>
          ))}
        </ol>,
      );
      continue;
    }

    if (trimmed.startsWith('>')) {
      const quoteLines = [];
      const start = i;
      while (i < lines.length && lines[i].trim().startsWith('>')) {
        quoteLines.push(lines[i].trim().replace(/^>\s?/, ''));
        i++;
      }
      blocks.push(
        <blockquote
          key={`${chunkKey}-q-${start}`}
          className="border-l-2 border-zinc-300 dark:border-zinc-700 pl-3 text-zinc-600 dark:text-zinc-300 space-y-1"
        >
          {quoteLines.map((ql, idx) => (
            <p key={idx} className="leading-relaxed">
              {renderInline(ql, `${chunkKey}-qi-${start}-${idx}`)}
            </p>
          ))}
        </blockquote>,
      );
      continue;
    }

    const paraLines = [];
    const start = i;
    while (i < lines.length) {
      const cur = lines[i].trim();
      if (isBlockBoundary(cur)) {
        break;
      }
      paraLines.push(cur);
      i++;
    }
    if (paraLines.length > 0) {
      blocks.push(
        <p key={`${chunkKey}-p-${start}`} className="leading-relaxed">
          {paraLines.map((pl, idx) => (
            <Fragment key={idx}>
              {idx > 0 && <br />}
              {renderInline(pl, `${chunkKey}-pi-${start}-${idx}`)}
            </Fragment>
          ))}
        </p>,
      );
    }

    if (i === startIdx) {
      i++;
    }
  }

  return blocks;
}

export function MarkdownMessage({ content = '' }) {
  const normalized = String(content || '').replace(/\r\n/g, '\n');
  if (!normalized.trim()) return null;

  const segments = normalized.split(/(```[\w-]*\n[\s\S]*?```)/g);

  return (
    <div className="space-y-2 text-sm text-zinc-800 dark:text-zinc-200 break-words">
      {segments.map((seg, idx) => {
        if (!seg) return null;
        if (seg.startsWith('```') && seg.endsWith('```')) {
          const inner = seg.replace(/^```[\w-]*\n?/, '').replace(/```$/, '').trimEnd();
          return (
            <pre
              key={`code-${idx}`}
              className="rounded-md border border-zinc-200 bg-zinc-100 p-3 overflow-x-auto font-mono text-xs text-zinc-800 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-200"
            >
              <code>{inner}</code>
            </pre>
          );
        }
        return <Fragment key={`md-${idx}`}>{renderMarkdownBlocks(seg, `c-${idx}`)}</Fragment>;
      })}
    </div>
  );
}

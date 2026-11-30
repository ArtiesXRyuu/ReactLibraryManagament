import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiError, api } from '../../../lib/api';
import { useResource } from '../../../lib/useResource';
import { Empty, LoadError, Loading, NotFound, PageHeader, Pagination, bookIdFromPath } from '../../Utils/Screen';

function Ratings({ id }: { id: number }) {
    const [page, setPage] = useState(0);
    const list = useResource(`${id}/${page}`, signal => api.reviews(id, page, signal));
    if (list.result.state === 'error' && list.result.error instanceof ApiError && list.result.error.status === 404) {
        return <NotFound book />;
    }
    return <section className="shell page readable">
        <Link className="back-link" to={`/checkout/${id}`}>← Book details</Link>
        <PageHeader title="Reader ratings" />
        {list.result.state === 'loading' && <Loading label="Loading ratings…" />}
        {list.result.state === 'error' && <LoadError error={list.result.error} retry={list.refresh} />}
        {list.result.state === 'ready' && <>
            {list.result.value.items.length ? <ul className="record-list">
                {list.result.value.items.map(review => <li key={review.id} className="surface record">
                    <strong>{review.rating} / 5</strong>
                    <time dateTime={review.date}>{review.date.slice(0, 10)}</time>
                </li>)}
            </ul> : <Empty>There are no ratings here yet.</Empty>}
            <Pagination page={list.result.value} change={setPage} />
        </>}
    </section>;
}

export function ReviewListPage() {
    const id = bookIdFromPath(useParams().bookId);
    return id === undefined ? <NotFound book /> : <Ratings key={id} id={id} />;
}
